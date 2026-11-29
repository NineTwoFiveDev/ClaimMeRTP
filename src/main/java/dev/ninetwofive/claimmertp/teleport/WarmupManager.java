package dev.ninetwofive.claimmertp.teleport;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.scheduler.ScheduledTask;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.settings.WarmupSettings;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Runs the countdown before a teleport and cancels it when the player moves, takes damage or leaves.
 *
 * <p>Each warmup is a timer on the player's own entity scheduler, so on Folia it follows the player
 * between regions; if the player is removed the scheduler's retired callback cancels it with
 * {@link WarmupCancelReason#QUIT}. Movement and damage are reported by listeners through
 * {@link #handleMove} and {@link #handleDamage}.</p>
 *
 * <p>Thread-safe. Completion and cancellation race safely: exactly one of the two callbacks runs. A
 * cancel from another thread hides the boss bar on the player's own thread.</p>
 */
public final class WarmupManager {

    /** Permission that skips the warmup. */
    public static final String BYPASS_PERMISSION = "claimmertp.bypass.warmup";

    /** Timer period: smooth boss bar without per-tick work. */
    static final long PERIOD_TICKS = 2L;

    private final TaskScheduler scheduler;
    private final Messages messages;
    private final Supplier<WarmupSettings> settings;
    private final Map<UUID, Warmup> active = new ConcurrentHashMap<>();

    /**
     * Creates a manager.
     *
     * @param scheduler the plugin scheduler
     * @param messages  the message renderer
     * @param settings  supplies the current warmup settings
     */
    public WarmupManager(@NotNull TaskScheduler scheduler, @NotNull Messages messages,
                         @NotNull Supplier<WarmupSettings> settings) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Starts a warmup. Must be called on the player's thread. Any warmup the player already has is
     * cancelled with {@link WarmupCancelReason#ABORTED} first.
     *
     * @param player     the player
     * @param seconds    the length, at least 1
     * @param onComplete runs on the player's thread when the countdown finishes
     * @param onCancel   runs once if the warmup is cancelled instead
     * @return {@code true} if started; {@code false} if the player was already removed
     */
    public boolean start(@NotNull Player player, int seconds, @NotNull Runnable onComplete,
                         @NotNull Consumer<WarmupCancelReason> onCancel) {
        Objects.requireNonNull(player, "player");
        cancel(player.getUniqueId(), WarmupCancelReason.ABORTED);
        WarmupSettings config = settings.get();
        Warmup warmup = new Warmup(player, Math.max(1, seconds) * 20L, config, onComplete, onCancel);
        active.put(player.getUniqueId(), warmup);
        warmup.render();
        ScheduledTask task = scheduler.runAtEntityTimer(player, warmup::tick,
                () -> cancel(player.getUniqueId(), WarmupCancelReason.QUIT), PERIOD_TICKS, PERIOD_TICKS);
        if (task == null) {
            active.remove(player.getUniqueId(), warmup);
            warmup.cleanup();
            return false;
        }
        warmup.task = task;
        return true;
    }

    /**
     * Returns whether a player is warming up.
     *
     * @param playerId the player
     * @return {@code true} if a warmup is running
     */
    public boolean isWarmingUp(@NotNull UUID playerId) {
        return active.containsKey(playerId);
    }

    /**
     * Cancels a player's warmup, telling the player why when the reason has a message.
     *
     * @param playerId the player
     * @param reason   why
     * @return {@code true} if a warmup was cancelled
     */
    public boolean cancel(@NotNull UUID playerId, @NotNull WarmupCancelReason reason) {
        Warmup warmup = active.remove(playerId);
        return warmup != null && warmup.cancel(reason);
    }

    /**
     * Cancels the player's warmup if they moved further than {@code move-tolerance} from where it
     * started. Call from the player's thread, typically from {@code PlayerMoveEvent}.
     *
     * @param player the player
     * @param to     where the player is moving to
     */
    public void handleMove(@NotNull Player player, @NotNull Location to) {
        Warmup warmup = active.get(player.getUniqueId());
        if (warmup == null || !warmup.config.cancelOnMove()) {
            return;
        }
        Location origin = warmup.origin;
        double tolerance = warmup.config.moveTolerance();
        if (!Objects.equals(origin.getWorld(), to.getWorld()) || origin.distanceSquared(to) > tolerance * tolerance) {
            cancel(player.getUniqueId(), WarmupCancelReason.MOVED);
        }
    }

    /**
     * Cancels the player's warmup if damage cancels warmups. Call from the player's thread, typically
     * from {@code EntityDamageEvent}.
     *
     * @param player the damaged player
     */
    public void handleDamage(@NotNull Player player) {
        Warmup warmup = active.get(player.getUniqueId());
        if (warmup != null && warmup.config.cancelOnDamage()) {
            cancel(player.getUniqueId(), WarmupCancelReason.DAMAGED);
        }
    }

    /**
     * Cancels every warmup, for example on shutdown.
     *
     * @param reason why
     */
    public void cancelAll(@NotNull WarmupCancelReason reason) {
        for (UUID id : List.copyOf(active.keySet())) {
            cancel(id, reason);
        }
    }

    /** One player's countdown. */
    private final class Warmup {

        private final Player player;
        private final long totalTicks;
        private final WarmupSettings config;
        private final Runnable onComplete;
        private final Consumer<WarmupCancelReason> onCancel;
        private final Location origin;
        private final AtomicBoolean finished = new AtomicBoolean();
        private final @Nullable BossBar bossBar;
        private volatile @Nullable ScheduledTask task;
        private long remainingTicks;
        private long lastShownSeconds = -1;

        private Warmup(@NotNull Player player, long totalTicks, @NotNull WarmupSettings config,
                       @NotNull Runnable onComplete, @NotNull Consumer<WarmupCancelReason> onCancel) {
            this.player = player;
            this.totalTicks = totalTicks;
            this.remainingTicks = totalTicks;
            this.config = config;
            this.onComplete = onComplete;
            this.onCancel = onCancel;
            this.origin = player.getLocation();
            this.bossBar = config.bossBar()
                    ? BossBar.bossBar(Component.empty(), 1.0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS) : null;
        }

        /** Runs on the player's thread every {@link #PERIOD_TICKS}. */
        void tick() {
            if (finished.get()) {
                return;
            }
            remainingTicks -= PERIOD_TICKS;
            if (remainingTicks <= 0) {
                if (finished.compareAndSet(false, true)) {
                    active.remove(player.getUniqueId(), this);
                    cleanup();
                    onComplete.run();
                }
                return;
            }
            render();
        }

        void render() {
            long seconds = (remainingTicks + 19) / 20;
            if (bossBar != null) {
                Component name = messages.render(player, "warmup.boss-bar",
                        Placeholder.unparsed("seconds", Long.toString(seconds)));
                bossBar.name(name == null ? Component.empty() : name);
                bossBar.progress(Math.clamp((float) remainingTicks / totalTicks, 0.0f, 1.0f));
                if (lastShownSeconds < 0) {
                    player.showBossBar(bossBar);
                }
            }
            if (config.actionBar() && seconds != lastShownSeconds) {
                messages.sendActionBar(player, "warmup.action-bar",
                        Placeholder.unparsed("seconds", Long.toString(seconds)));
            }
            lastShownSeconds = seconds;
        }

        boolean cancel(@NotNull WarmupCancelReason reason) {
            if (!finished.compareAndSet(false, true)) {
                return false;
            }
            if (scheduler.isOwnedByCurrentRegion(player)) {
                cleanup();
            } else {
                ScheduledTask current = task;
                if (current != null) {
                    current.cancel();
                }
                scheduler.runAtEntity(player, this::cleanup, null);
            }
            String route = reason.messageRoute();
            if (route != null && reason != WarmupCancelReason.QUIT) {
                messages.send(player, route);
            }
            onCancel.accept(reason);
            return true;
        }

        void cleanup() {
            ScheduledTask current = task;
            if (current != null) {
                current.cancel();
            }
            if (bossBar != null) {
                player.hideBossBar(bossBar);
            }
            if (config.actionBar()) {
                player.sendActionBar(Component.empty());
            }
        }
    }
}
