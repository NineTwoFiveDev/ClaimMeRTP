package dev.ninetwofive.claimmertp.teleport;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.economy.EconomyService;
import dev.ninetwofive.claimmertp.scheduler.EntityRetiredException;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.search.RtpSearchService;
import dev.ninetwofive.claimmertp.search.SearchQueue;
import dev.ninetwofive.claimmertp.search.SearchRequest;
import dev.ninetwofive.claimmertp.search.SearchResult;
import dev.ninetwofive.claimmertp.settings.EconomySettings;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.settings.TeleportSettings;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import dev.ninetwofive.claimmertp.util.Text;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Runs a full random teleport: checks, cost, search, warmup, teleport, arrival effects and cooldown.
 *
 * <h2>Flow</h2>
 * <ol>
 *   <li>On the player's thread: the world must be enabled, the player must not already have an RTP in
 *       progress, must be off cooldown and must be able to pay. With {@code charge-upfront} the cost is
 *       taken now.</li>
 *   <li>The search starts immediately and the warmup runs at the same time, so search time is hidden
 *       behind the countdown.</li>
 *   <li>When both are done, back on the player's thread: the cost is taken now if not taken upfront,
 *       nearby chunks are preloaded asynchronously, and the player is teleported with
 *       {@code teleportAsync}.</li>
 *   <li>On arrival: fall distance and velocity are reset, arrival protection starts, the sound, title
 *       and message play, and the cooldown starts.</li>
 * </ol>
 *
 * <p>Any failure along the way (warmup cancelled, nothing found, teleport refused) refunds an upfront
 * charge when {@code refund-on-failure} is on; a failed teleport always refunds. The player is told the
 * outcome, and the returned future reports it.</p>
 *
 * <p>Thread-safe. One request per player at a time.</p>
 */
public final class TeleportService {

    /** Permission that skips the cost. */
    public static final String BYPASS_COST_PERMISSION = "claimmertp.bypass.cost";

    private final TaskScheduler scheduler;
    private final Supplier<RtpSettings> settings;
    private final Messages messages;
    private final RtpSearchService search;
    private final WarmupManager warmups;
    private final CooldownManager cooldowns;
    private final Supplier<EconomyService> economy;
    private final Logger logger;
    private final Map<UUID, Request> pending = new ConcurrentHashMap<>();
    private final Map<UUID, Long> protectedUntil = new ConcurrentHashMap<>();
    private volatile boolean shutdown;
    /** Set once the "RTP is free" warning has been logged; cleared when the economy comes back. */
    private volatile boolean warnedNoEconomy;

    /**
     * Creates the service.
     *
     * @param scheduler the plugin scheduler
     * @param settings  supplies the current settings
     * @param messages  the message renderer
     * @param search    the location search
     * @param warmups   the warmup manager
     * @param cooldowns the cooldown manager
     * @param economy   supplies the economy service (re-read per request so NineTwoFiveBanking can load late)
     * @param logger    for unexpected errors
     */
    public TeleportService(@NotNull TaskScheduler scheduler, @NotNull Supplier<RtpSettings> settings,
                           @NotNull Messages messages, @NotNull RtpSearchService search,
                           @NotNull WarmupManager warmups, @NotNull CooldownManager cooldowns,
                           @NotNull Supplier<EconomyService> economy, @NotNull Logger logger) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.search = Objects.requireNonNull(search, "search");
        this.warmups = Objects.requireNonNull(warmups, "warmups");
        this.cooldowns = Objects.requireNonNull(cooldowns, "cooldowns");
        this.economy = Objects.requireNonNull(economy, "economy");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Starts an RTP for a player. Safe from any thread; the work moves to the player's thread.
     *
     * @param player  the player
     * @param options how to run it
     * @return completes with the outcome once the player has been told
     */
    public @NotNull CompletableFuture<RtpOutcome> request(@NotNull Player player, @NotNull RtpOptions options) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(options, "options");
        if (shutdown) {
            return CompletableFuture.completedFuture(RtpOutcome.SHUTTING_DOWN);
        }
        return scheduler.supplyAtEntity(player, () -> begin(player, options))
                .thenCompose(future -> future)
                .exceptionally(error -> {
                    if (!(unwrap(error) instanceof EntityRetiredException)) {
                        logger.log(Level.WARNING, "RTP request for " + player.getName() + " failed", unwrap(error));
                    }
                    Request leftover = pending.get(player.getUniqueId());
                    if (leftover != null) {
                        leftover.fail(RtpOutcome.PLAYER_OFFLINE, null);
                    }
                    return RtpOutcome.PLAYER_OFFLINE;
                });
    }

    /**
     * Returns what an RTP into a world costs a player, before any per-source rule switches the cost off.
     *
     * @param hasPermission the player's permission check
     * @param economy       the economy settings
     * @param world         the target world's settings
     * @return the cost, 0 when free, disabled or bypassed
     */
    public static double costFor(@NotNull Predicate<String> hasPermission,
                                 @NotNull EconomySettings economy, @NotNull WorldSettings world) {
        if (!economy.enabled() || hasPermission.test(BYPASS_COST_PERMISSION)) {
            return 0.0;
        }
        return Math.max(0.0, world.cost().orElse(economy.cost()));
    }

    /**
     * Cancels a player's RTP, for example when they quit. Refunds as configured.
     *
     * @param playerId the player
     * @return {@code true} if the player had one in progress
     */
    public boolean cancel(@NotNull UUID playerId) {
        Request request = pending.get(playerId);
        if (request == null) {
            return false;
        }
        warmups.cancel(playerId, WarmupCancelReason.ABORTED);
        request.fail(RtpOutcome.CANCELLED, null);
        return true;
    }

    /**
     * Returns whether a player has an RTP in progress.
     *
     * @param playerId the player
     * @return {@code true} if so
     */
    public boolean isBusy(@NotNull UUID playerId) {
        return pending.containsKey(playerId);
    }

    /**
     * Returns whether a player is inside their post-arrival damage protection window. Damage listeners
     * should cancel damage while this is {@code true}.
     *
     * @param playerId the player
     * @return {@code true} if damage should be ignored
     */
    public boolean isProtected(@NotNull UUID playerId) {
        Long until = protectedUntil.get(playerId);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            protectedUntil.remove(playerId, until);
            return false;
        }
        return true;
    }

    /**
     * Ends arrival protection early, for example when the player attacks something.
     *
     * @param playerId the player
     */
    public void clearProtection(@NotNull UUID playerId) {
        protectedUntil.remove(playerId);
    }

    /**
     * Ends every request (refunding as configured) and refuses new ones.
     */
    public void shutdown() {
        shutdown = true;
        warmups.cancelAll(WarmupCancelReason.SHUTDOWN);
        for (Request request : List.copyOf(pending.values())) {
            request.fail(RtpOutcome.SHUTTING_DOWN, null);
        }
        pending.clear();
        protectedUntil.clear();
    }

    // ------------------------------------------------------------------ flow

    /** Runs on the player's thread. */
    private @NotNull CompletableFuture<RtpOutcome> begin(@NotNull Player player, @NotNull RtpOptions options) {
        RtpSettings snapshot = settings.get();
        World world = options.world();
        Optional<WorldSettings> worldSettings = snapshot.enabledWorld(world.getName());
        if (worldSettings.isEmpty()) {
            messages.send(player, "rtp.world-disabled", Placeholder.unparsed("world", world.getName()));
            return done(RtpOutcome.WORLD_DISABLED);
        }
        WorldSettings ws = worldSettings.get();
        UUID id = player.getUniqueId();
        Request request = new Request(player, options, snapshot);
        if (pending.putIfAbsent(id, request) != null || search.isSearching(id)) {
            pending.remove(id, request);
            messages.send(player, "rtp.already-searching");
            return done(RtpOutcome.ALREADY_ACTIVE);
        }

        // Cooldown.
        int cooldownSeconds = options.applyCooldown()
                ? CooldownManager.cooldownSeconds(player::hasPermission, snapshot.cooldown(), ws) : 0;
        request.cooldownSeconds = cooldownSeconds;
        if (cooldownSeconds > 0) {
            Duration remaining = cooldowns.remaining(id);
            if (!remaining.isZero()) {
                messages.send(player, "cooldown.active",
                        Placeholder.parsed("time", messages.formatDuration(remaining)));
                return request.finishQuietly(RtpOutcome.ON_COOLDOWN);
            }
        }

        // Cost.
        EconomySettings eco = snapshot.economy();
        double cost = options.applyCost() ? costFor(player::hasPermission, eco, ws) : 0.0;
        EconomyService money = cost > 0 ? economy.get() : null;
        if (money != null && !usable(money)) {
            // No NineTwoFiveBanking: let the player go for free rather than block /rtp.
            cost = 0.0;
            money = null;
        }
        request.cost = cost;
        if (money != null) {
            request.economy = money;
            double balance = money.balance(player);
            if (balance < cost) {
                sendInsufficient(player, money, cost, balance);
                return request.finishQuietly(RtpOutcome.INSUFFICIENT_FUNDS);
            }
            if (eco.chargeUpfront()) {
                if (!money.withdraw(player, cost)) {
                    sendInsufficient(player, money, cost, money.balance(player));
                    return request.finishQuietly(RtpOutcome.INSUFFICIENT_FUNDS);
                }
                request.charged = cost;
                messages.send(player, "economy.charged", Placeholder.unparsed("amount", money.format(cost)));
            }
        }

        if (cooldownSeconds > 0 && !snapshot.cooldown().onlyOnSuccess()) {
            cooldowns.start(id, cooldownSeconds);
        }

        // Search and warmup run side by side.
        SearchRequest searchRequest = new SearchRequest(world.getUID(), id, options.biomes(), options.source(),
                OptionalInt.empty());
        SearchQueue.Ticket ticket = search.submit(searchRequest);
        request.searchFuture = ticket.result();
        if (ticket.queuePosition() > 0) {
            messages.send(player, "rtp.queued", Placeholder.unparsed("position", Integer.toString(ticket.queuePosition())));
        } else if (ticket.queuePosition() == 0) {
            messages.send(player, "rtp.searching");
        }

        ticket.result().whenComplete((result, error) ->
                request.searchDone(error == null ? result : new SearchResult.Refused(SearchResult.RefusalReason.CANCELLED)));
        if (request.outcome.isDone()) {
            // Refused straight away (queue full, world gone): already reported and refunded.
            return request.outcome;
        }

        boolean warmup = options.applyWarmup() && snapshot.warmup().isActive()
                && !player.hasPermission(WarmupManager.BYPASS_PERMISSION);
        if (warmup) {
            int seconds = snapshot.warmup().seconds();
            messages.send(player, "warmup.started", Placeholder.unparsed("seconds", Integer.toString(seconds)));
            if (!warmups.start(player, seconds, request::warmupDone, request::warmupCancelled)) {
                request.fail(RtpOutcome.PLAYER_OFFLINE, null);
                return request.outcome;
            }
        } else {
            request.warmupDone();
        }
        return request.outcome;
    }

    /**
     * Returns whether charges can be made. When they cannot, logs one warning that RTP costs are switched on but
     * teleports are free because NineTwoFiveBanking is missing, and logs it again only after it has come back.
     */
    private boolean usable(@NotNull EconomyService money) {
        if (money.isAvailable()) {
            warnedNoEconomy = false;
            return true;
        }
        if (!warnedNoEconomy) {
            warnedNoEconomy = true;
            logger.warning("economy.enabled is true but NineTwoFiveBanking is not available: RTP is free until it is.");
        }
        return false;
    }

    private void sendInsufficient(@NotNull Player player, @NotNull EconomyService money, double cost, double balance) {
        messages.send(player, "economy.insufficient-funds",
                Placeholder.unparsed("amount", money.format(cost)),
                Placeholder.unparsed("balance", money.format(balance)));
    }

    private static @NotNull CompletableFuture<RtpOutcome> done(@NotNull RtpOutcome outcome) {
        return CompletableFuture.completedFuture(outcome);
    }

    private static @NotNull Throwable unwrap(@NotNull Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException
                || current instanceof ExecutionException) && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /** One player's request. Transitions are guarded by this object's monitor. */
    private final class Request {

        private final Player player;
        private final UUID id;
        private final RtpOptions options;
        private final RtpSettings snapshot;
        private final CompletableFuture<RtpOutcome> outcome = new CompletableFuture<>();
        private int cooldownSeconds;
        private double cost;
        private double charged;
        private @Nullable EconomyService economy;
        private @Nullable CompletableFuture<SearchResult> searchFuture;
        private @Nullable SearchResult.Found found;
        private boolean warmupFinished;
        private boolean teleporting;
        private final AtomicBoolean ending = new AtomicBoolean();

        private Request(@NotNull Player player, @NotNull RtpOptions options, @NotNull RtpSettings snapshot) {
            this.player = player;
            this.id = player.getUniqueId();
            this.options = options;
            this.snapshot = snapshot;
        }

        /** Ends a request that never charged or searched. */
        @NotNull CompletableFuture<RtpOutcome> finishQuietly(@NotNull RtpOutcome result) {
            pending.remove(id, this);
            outcome.complete(result);
            return outcome;
        }

        void warmupDone() {
            boolean ready;
            synchronized (this) {
                warmupFinished = true;
                ready = readyLocked();
            }
            if (ready) {
                teleport();
            }
        }

        void warmupCancelled(@NotNull WarmupCancelReason reason) {
            if (reason == WarmupCancelReason.ABORTED) {
                return;
            }
            fail(reason == WarmupCancelReason.QUIT ? RtpOutcome.PLAYER_OFFLINE
                    : reason == WarmupCancelReason.SHUTDOWN ? RtpOutcome.SHUTTING_DOWN : RtpOutcome.CANCELLED, null);
        }

        void searchDone(@NotNull SearchResult result) {
            if (outcome.isDone()) {
                return;
            }
            switch (result) {
                case SearchResult.Found f -> {
                    boolean ready;
                    synchronized (this) {
                        found = f;
                        ready = readyLocked();
                    }
                    if (ready) {
                        teleport();
                    }
                }
                case SearchResult.NotFound notFound -> fail(RtpOutcome.NOT_FOUND, "rtp.failed",
                        Placeholder.unparsed("attempts", Integer.toString(notFound.attempts())));
                case SearchResult.Refused refused -> {
                    switch (refused.reason()) {
                        case QUEUE_FULL -> fail(RtpOutcome.QUEUE_FULL, "rtp.queue-full");
                        case ALREADY_SEARCHING -> fail(RtpOutcome.ALREADY_ACTIVE, "rtp.already-searching");
                        case WORLD_DISABLED, WORLD_NOT_FOUND -> fail(RtpOutcome.WORLD_DISABLED, "rtp.world-disabled",
                                Placeholder.unparsed("world", options.world().getName()));
                        case SHUTTING_DOWN -> fail(RtpOutcome.SHUTTING_DOWN, null);
                        case CANCELLED -> fail(RtpOutcome.CANCELLED, null);
                    }
                }
            }
        }

        private boolean readyLocked() {
            if (warmupFinished && found != null && !teleporting && !outcome.isDone()) {
                teleporting = true;
                return true;
            }
            return false;
        }

        /** Moves to the player's thread, settles a deferred charge, preloads and teleports. */
        private void teleport() {
            SearchResult.Found target = Objects.requireNonNull(found, "found");
            boolean scheduled = scheduler.runAtEntity(player, () -> {
                if (outcome.isDone()) {
                    return;
                }
                if (cost > 0 && charged == 0) {
                    EconomyService money = economy != null ? economy : TeleportService.this.economy.get();
                    economy = money;
                    if (!usable(money)) {
                        cost = 0.0;
                    } else if (!money.withdraw(player, cost)) {
                        sendInsufficient(player, money, cost, money.balance(player));
                        finish(RtpOutcome.INSUFFICIENT_FUNDS);
                        return;
                    }
                    if (cost > 0) {
                        charged = cost;
                        messages.send(player, "economy.charged", Placeholder.unparsed("amount", money.format(cost)));
                    }
                }
                preload(target.location(), snapshot.teleport().preloadRadius())
                        .thenCompose(ignored -> scheduler.teleport(player, target.location(),
                                PlayerTeleportEvent.TeleportCause.PLUGIN))
                        .whenComplete((success, error) -> {
                            if (error != null || !Boolean.TRUE.equals(success)) {
                                if (error != null) {
                                    logger.log(Level.WARNING, "RTP teleport of " + player.getName() + " failed", unwrap(error));
                                }
                                refund(true);
                                fail(RtpOutcome.TELEPORT_FAILED, "rtp.teleport-failed");
                                return;
                            }
                            scheduler.runAtEntity(player, () -> arrive(target), () -> finish(RtpOutcome.PLAYER_OFFLINE));
                        });
            }, () -> fail(RtpOutcome.PLAYER_OFFLINE, null)) != null;
            if (!scheduled) {
                fail(RtpOutcome.PLAYER_OFFLINE, null);
            }
        }

        /** Runs on the player's thread after a successful teleport. */
        private void arrive(@NotNull SearchResult.Found target) {
            TeleportSettings effects = snapshot.teleport();
            if (effects.resetFallDistance()) {
                player.setFallDistance(0.0f);
                player.setVelocity(new Vector());
            }
            if (effects.invulnerabilitySeconds() > 0) {
                protectedUntil.put(id, System.currentTimeMillis() + effects.invulnerabilitySeconds() * 1000L);
            }
            Location at = target.location();
            TagResolver placeholders = TagResolver.resolver(
                    Placeholder.unparsed("x", Integer.toString(at.getBlockX())),
                    Placeholder.unparsed("y", Integer.toString(at.getBlockY())),
                    Placeholder.unparsed("z", Integer.toString(at.getBlockZ())),
                    Placeholder.unparsed("world", options.world().getName()),
                    Placeholder.unparsed("biome", Text.displayName(target.biome())),
                    Placeholder.unparsed("attempts", Integer.toString(target.attempts())));
            if (effects.soundEnabled()) {
                player.playSound(Sound.sound(Key.key(effects.sound().getNamespace(), effects.sound().getKey()),
                        Sound.Source.PLAYER, effects.soundVolume(), effects.soundPitch()), Sound.Emitter.self());
            }
            if (effects.titleEnabled()) {
                Component title = messages.render(player, "rtp.title", placeholders);
                Component subtitle = messages.render(player, "rtp.subtitle", placeholders);
                if (title != null || subtitle != null) {
                    player.showTitle(Title.title(title == null ? Component.empty() : title,
                            subtitle == null ? Component.empty() : subtitle,
                            Title.Times.times(Duration.ofMillis(effects.titleFadeInMs()),
                                    Duration.ofMillis(effects.titleStayMs()),
                                    Duration.ofMillis(effects.titleFadeOutMs()))));
                }
            }
            messages.send(player, "rtp.success", placeholders);
            if (cooldownSeconds > 0 && snapshot.cooldown().onlyOnSuccess()) {
                cooldowns.start(id, cooldownSeconds);
            }
            finish(RtpOutcome.TELEPORTED);
        }

        /**
         * Ends the request with a failure: stops the warmup and search, refunds as configured and
         * tells the player.
         */
        void fail(@NotNull RtpOutcome result, @Nullable String route, @NotNull TagResolver... resolvers) {
            if (outcome.isDone() || !ending.compareAndSet(false, true)) {
                return;
            }
            warmups.cancel(id, WarmupCancelReason.ABORTED);
            CompletableFuture<SearchResult> running = searchFuture;
            if (running != null && !running.isDone()) {
                search.cancel(id);
            }
            if (result != RtpOutcome.TELEPORT_FAILED) {
                refund(false);
            }
            if (route != null && player.isOnline()) {
                messages.send(player, route, resolvers);
            }
            finish(result);
        }

        private void finish(@NotNull RtpOutcome result) {
            pending.remove(id, this);
            outcome.complete(result);
        }

        /**
         * Returns an upfront charge.
         *
         * @param always refund even if {@code refund-on-failure} is off (used when the teleport itself failed)
         */
        private void refund(boolean always) {
            double amount;
            synchronized (this) {
                amount = charged;
                if (amount <= 0 || (!always && !snapshot.economy().refundOnFailure())) {
                    return;
                }
                charged = 0;
            }
            EconomyService money = economy != null ? economy : TeleportService.this.economy.get();
            Runnable pay = () -> {
                if (money.deposit(player, amount) && player.isOnline()) {
                    messages.send(player, "economy.refunded", Placeholder.unparsed("amount", money.format(amount)));
                } else if (!player.isOnline()) {
                    logger.fine("Refunded " + amount + " to offline player " + id);
                }
            };
            if (shutdown) {
                runRefundNow(money, amount);
                return;
            }
            if (player.isOnline() && scheduler.runAtEntity(player, pay, () -> refundOffline(money, amount)) != null) {
                return;
            }
            refundOffline(money, amount);
        }

        private void refundOffline(@NotNull EconomyService money, double amount) {
            OfflinePlayer offline = player;
            scheduler.runGlobal(() -> {
                if (!money.deposit(offline, amount)) {
                    logger.warning("Could not refund " + amount + " to " + offline.getName() + " (" + id + ")");
                }
            });
        }

        private void runRefundNow(@NotNull EconomyService money, double amount) {
            try {
                if (!money.deposit(player, amount)) {
                    logger.warning("Could not refund " + amount + " to " + player.getName() + " during shutdown");
                }
            } catch (RuntimeException error) {
                logger.log(Level.WARNING, "Refund to " + player.getName() + " failed during shutdown", error);
            }
        }
    }

    /**
     * Loads the chunks around a destination (not the centre, which {@code teleportAsync} loads itself),
     * so the player doesn't arrive at the edge of unloaded terrain. Never blocks.
     */
    private static @NotNull CompletableFuture<Void> preload(@NotNull Location target, int radius) {
        World world = target.getWorld();
        if (world == null || radius <= 0) {
            return CompletableFuture.completedFuture(null);
        }
        int cx = target.getBlockX() >> 4;
        int cz = target.getBlockZ() >> 4;
        List<CompletableFuture<?>> loads = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx != 0 || dz != 0) {
                    loads.add(world.getChunkAtAsync(cx + dx, cz + dz, true).exceptionally(error -> null));
                }
            }
        }
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                .orTimeout(10, TimeUnit.SECONDS)
                .exceptionally(error -> null);
    }
}
