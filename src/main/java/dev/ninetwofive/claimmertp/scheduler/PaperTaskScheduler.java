package dev.ninetwofive.claimmertp.scheduler;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link TaskScheduler} for single-threaded servers (Paper, Purpur, and other Bukkit forks
 * without regionized threading).
 *
 * <p>Global, region and entity contexts all map to the main server thread. Entity tasks check
 * {@link Entity#isValid()} before each run and call the {@code retired} callback instead when the
 * entity has been removed, matching Folia's entity scheduler semantics.</p>
 *
 * <p>This is the only class in the plugin allowed to use {@link BukkitScheduler}.</p>
 */
public final class PaperTaskScheduler implements TaskScheduler {

    private static final long MILLIS_PER_TICK = 50L;

    private final Plugin plugin;
    private final BukkitScheduler scheduler;

    /**
     * Creates a scheduler bound to a plugin.
     *
     * @param plugin the owning plugin
     */
    public PaperTaskScheduler(@NotNull Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.scheduler = plugin.getServer().getScheduler();
    }

    // ------------------------------------------------------------------ global

    @Override
    public @NotNull ScheduledTask runGlobal(@NotNull Runnable task) {
        Objects.requireNonNull(task, "task");
        return wrap(scheduler.runTask(plugin, task), false);
    }

    @Override
    public @NotNull ScheduledTask runGlobalLater(@NotNull Runnable task, long delayTicks) {
        Objects.requireNonNull(task, "task");
        return wrap(scheduler.runTaskLater(plugin, task, atLeastOne(delayTicks)), false);
    }

    @Override
    public @NotNull ScheduledTask runGlobalTimer(@NotNull Runnable task, long delayTicks, long periodTicks) {
        Objects.requireNonNull(task, "task");
        return wrap(scheduler.runTaskTimer(plugin, task, atLeastOne(delayTicks), atLeastOne(periodTicks)), true);
    }

    // ------------------------------------------------------------------ region

    @Override
    public @NotNull ScheduledTask runAtLocation(@NotNull Location location, @NotNull Runnable task) {
        requireWorld(location);
        return runGlobal(task);
    }

    @Override
    public @NotNull ScheduledTask runAtLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks) {
        requireWorld(location);
        return runGlobalLater(task, delayTicks);
    }

    @Override
    public @NotNull ScheduledTask runAtLocationTimer(@NotNull Location location, @NotNull Runnable task,
                                                     long delayTicks, long periodTicks) {
        requireWorld(location);
        return runGlobalTimer(task, delayTicks, periodTicks);
    }

    @Override
    public @NotNull ScheduledTask runAtChunk(@NotNull World world, int chunkX, int chunkZ, @NotNull Runnable task) {
        Objects.requireNonNull(world, "world");
        return runGlobal(task);
    }

    // ------------------------------------------------------------------ entity

    @Override
    public @Nullable ScheduledTask runAtEntity(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        if (!entity.isValid()) {
            return null;
        }
        return wrap(scheduler.runTask(plugin, () -> runIfValid(entity, task, retired)), false);
    }

    @Override
    public @Nullable ScheduledTask runAtEntityLater(@NotNull Entity entity, @NotNull Runnable task,
                                                    @Nullable Runnable retired, long delayTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        if (!entity.isValid()) {
            return null;
        }
        return wrap(scheduler.runTaskLater(plugin, () -> runIfValid(entity, task, retired), atLeastOne(delayTicks)), false);
    }

    @Override
    public @Nullable ScheduledTask runAtEntityTimer(@NotNull Entity entity, @NotNull Runnable task,
                                                    @Nullable Runnable retired, long delayTicks, long periodTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        if (!entity.isValid()) {
            return null;
        }
        EntityTimer timer = new EntityTimer(entity, task, retired);
        BukkitTask handle = scheduler.runTaskTimer(plugin, timer, atLeastOne(delayTicks), atLeastOne(periodTicks));
        timer.bind(handle);
        return wrap(handle, true);
    }

    // ------------------------------------------------------------------ async

    @Override
    public @NotNull ScheduledTask runAsync(@NotNull Runnable task) {
        Objects.requireNonNull(task, "task");
        return wrap(scheduler.runTaskAsynchronously(plugin, task), false);
    }

    @Override
    public @NotNull ScheduledTask runAsyncLater(@NotNull Runnable task, @NotNull Duration delay) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(delay, "delay");
        if (delay.isNegative() || delay.isZero()) {
            return runAsync(task);
        }
        return wrap(scheduler.runTaskLaterAsynchronously(plugin, task, toTicks(delay)), false);
    }

    @Override
    public @NotNull ScheduledTask runAsyncTimer(@NotNull Runnable task, @NotNull Duration delay, @NotNull Duration period) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        if (period.isNegative() || period.isZero()) {
            throw new IllegalArgumentException("Async timer period must be positive, got " + period);
        }
        long delayTicks = delay.isNegative() || delay.isZero() ? 0L : toTicks(delay);
        return wrap(scheduler.runTaskTimerAsynchronously(plugin, task, delayTicks, toTicks(period)), true);
    }

    // ------------------------------------------------------------------ thread checks

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Location location) {
        return plugin.getServer().isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Entity entity) {
        return plugin.getServer().isPrimaryThread();
    }

    @Override
    public boolean isGlobalThread() {
        return plugin.getServer().isPrimaryThread();
    }

    @Override
    public boolean isRegionized() {
        return false;
    }

    @Override
    public void cancelAll() {
        scheduler.cancelTasks(plugin);
    }

    // ------------------------------------------------------------------ internals

    private static void runIfValid(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired) {
        if (entity.isValid()) {
            task.run();
        } else if (retired != null) {
            retired.run();
        }
    }

    private static long atLeastOne(long ticks) {
        return Math.max(1L, ticks);
    }

    private static long toTicks(@NotNull Duration duration) {
        long millis = duration.toMillis();
        return Math.max(1L, (millis + MILLIS_PER_TICK - 1) / MILLIS_PER_TICK);
    }

    private static void requireWorld(@NotNull Location location) {
        Objects.requireNonNull(location, "location");
        if (location.getWorld() == null) {
            throw new IllegalArgumentException("Location has no world: " + location);
        }
    }

    private @NotNull ScheduledTask wrap(@NotNull BukkitTask task, boolean repeating) {
        return new BukkitScheduledTask(task, repeating);
    }

    /** Repeating entity task that cancels itself and fires {@code retired} once the entity is gone. */
    private static final class EntityTimer implements Runnable {

        private final Entity entity;
        private final Runnable task;
        private final @Nullable Runnable retired;
        private final AtomicBoolean finished = new AtomicBoolean();
        private volatile @Nullable BukkitTask handle;

        private EntityTimer(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired) {
            this.entity = entity;
            this.task = task;
            this.retired = retired;
        }

        private void bind(@NotNull BukkitTask handle) {
            this.handle = handle;
        }

        @Override
        public void run() {
            if (finished.get()) {
                return;
            }
            if (entity.isValid()) {
                task.run();
                return;
            }
            if (finished.compareAndSet(false, true)) {
                BukkitTask current = handle;
                if (current != null) {
                    current.cancel();
                }
                if (retired != null) {
                    retired.run();
                }
            }
        }
    }

    /** Adapts a {@link BukkitTask} to {@link ScheduledTask}. */
    private record BukkitScheduledTask(@NotNull BukkitTask task, boolean repeating) implements ScheduledTask {

        @Override
        public void cancel() {
            task.cancel();
        }

        @Override
        public boolean isCancelled() {
            return task.isCancelled();
        }

        @Override
        public boolean isRepeating() {
            return repeating;
        }

        @Override
        public @NotNull Plugin getOwningPlugin() {
            return task.getOwner();
        }
    }
}
