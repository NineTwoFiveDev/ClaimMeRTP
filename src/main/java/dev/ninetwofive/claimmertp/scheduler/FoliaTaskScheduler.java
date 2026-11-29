package dev.ninetwofive.claimmertp.scheduler;

import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link TaskScheduler} backed by Folia's regionized schedulers.
 *
 * <ul>
 *   <li>Global work goes to the {@link GlobalRegionScheduler}.</li>
 *   <li>Location and chunk work goes to the {@link RegionScheduler}, which runs it on the thread
 *       ticking that region.</li>
 *   <li>Entity work goes to the entity's own {@link io.papermc.paper.threadedregions.scheduler.EntityScheduler},
 *       so it follows the entity between regions and reports removal through {@code retired}.</li>
 *   <li>Async work goes to the {@link AsyncScheduler}.</li>
 * </ul>
 *
 * <p>These APIs are part of the Paper API, so this class compiles against Paper and is only
 * instantiated when {@link dev.ninetwofive.claimmertp.platform.ServerPlatform#detect()} reports Folia.</p>
 */
public final class FoliaTaskScheduler implements TaskScheduler {

    private final Plugin plugin;
    private final Server server;
    private final GlobalRegionScheduler global;
    private final RegionScheduler region;
    private final AsyncScheduler async;

    /**
     * Creates a scheduler bound to a plugin.
     *
     * @param plugin the owning plugin
     */
    public FoliaTaskScheduler(@NotNull Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.server = plugin.getServer();
        this.global = server.getGlobalRegionScheduler();
        this.region = server.getRegionScheduler();
        this.async = server.getAsyncScheduler();
    }

    // ------------------------------------------------------------------ global

    @Override
    public @NotNull ScheduledTask runGlobal(@NotNull Runnable task) {
        Objects.requireNonNull(task, "task");
        return wrap(global.run(plugin, ignored -> task.run()));
    }

    @Override
    public @NotNull ScheduledTask runGlobalLater(@NotNull Runnable task, long delayTicks) {
        Objects.requireNonNull(task, "task");
        return wrap(global.runDelayed(plugin, ignored -> task.run(), atLeastOne(delayTicks)));
    }

    @Override
    public @NotNull ScheduledTask runGlobalTimer(@NotNull Runnable task, long delayTicks, long periodTicks) {
        Objects.requireNonNull(task, "task");
        return wrap(global.runAtFixedRate(plugin, ignored -> task.run(), atLeastOne(delayTicks), atLeastOne(periodTicks)));
    }

    // ------------------------------------------------------------------ region

    @Override
    public @NotNull ScheduledTask runAtLocation(@NotNull Location location, @NotNull Runnable task) {
        Objects.requireNonNull(task, "task");
        return wrap(region.run(plugin, requireWorld(location), ignored -> task.run()));
    }

    @Override
    public @NotNull ScheduledTask runAtLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks) {
        Objects.requireNonNull(task, "task");
        return wrap(region.runDelayed(plugin, requireWorld(location), ignored -> task.run(), atLeastOne(delayTicks)));
    }

    @Override
    public @NotNull ScheduledTask runAtLocationTimer(@NotNull Location location, @NotNull Runnable task,
                                                     long delayTicks, long periodTicks) {
        Objects.requireNonNull(task, "task");
        return wrap(region.runAtFixedRate(plugin, requireWorld(location), ignored -> task.run(),
                atLeastOne(delayTicks), atLeastOne(periodTicks)));
    }

    @Override
    public @NotNull ScheduledTask runAtChunk(@NotNull World world, int chunkX, int chunkZ, @NotNull Runnable task) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(task, "task");
        return wrap(region.run(plugin, world, chunkX, chunkZ, ignored -> task.run()));
    }

    // ------------------------------------------------------------------ entity

    @Override
    public @Nullable ScheduledTask runAtEntity(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        return wrapNullable(entity.getScheduler().run(plugin, ignored -> task.run(), retired));
    }

    @Override
    public @Nullable ScheduledTask runAtEntityLater(@NotNull Entity entity, @NotNull Runnable task,
                                                    @Nullable Runnable retired, long delayTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        return wrapNullable(entity.getScheduler().runDelayed(plugin, ignored -> task.run(), retired, atLeastOne(delayTicks)));
    }

    @Override
    public @Nullable ScheduledTask runAtEntityTimer(@NotNull Entity entity, @NotNull Runnable task,
                                                    @Nullable Runnable retired, long delayTicks, long periodTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        return wrapNullable(entity.getScheduler().runAtFixedRate(plugin, ignored -> task.run(), retired,
                atLeastOne(delayTicks), atLeastOne(periodTicks)));
    }

    // ------------------------------------------------------------------ async

    @Override
    public @NotNull ScheduledTask runAsync(@NotNull Runnable task) {
        Objects.requireNonNull(task, "task");
        return wrap(async.runNow(plugin, ignored -> task.run()));
    }

    @Override
    public @NotNull ScheduledTask runAsyncLater(@NotNull Runnable task, @NotNull Duration delay) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(delay, "delay");
        long millis = delay.toMillis();
        if (millis <= 0L) {
            return runAsync(task);
        }
        return wrap(async.runDelayed(plugin, ignored -> task.run(), millis, TimeUnit.MILLISECONDS));
    }

    @Override
    public @NotNull ScheduledTask runAsyncTimer(@NotNull Runnable task, @NotNull Duration delay, @NotNull Duration period) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        long periodMillis = period.toMillis();
        if (periodMillis <= 0L) {
            throw new IllegalArgumentException("Async timer period must be at least 1ms, got " + period);
        }
        long delayMillis = Math.max(1L, delay.toMillis());
        return wrap(async.runAtFixedRate(plugin, ignored -> task.run(), delayMillis, periodMillis, TimeUnit.MILLISECONDS));
    }

    // ------------------------------------------------------------------ thread checks

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Location location) {
        return server.isOwnedByCurrentRegion(requireWorld(location));
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Entity entity) {
        return server.isOwnedByCurrentRegion(Objects.requireNonNull(entity, "entity"));
    }

    @Override
    public boolean isGlobalThread() {
        return server.isGlobalTickThread();
    }

    @Override
    public boolean isRegionized() {
        return true;
    }

    @Override
    public void cancelAll() {
        global.cancelTasks(plugin);
        async.cancelTasks(plugin);
    }

    // ------------------------------------------------------------------ internals

    private static long atLeastOne(long ticks) {
        return Math.max(1L, ticks);
    }

    private static @NotNull Location requireWorld(@NotNull Location location) {
        Objects.requireNonNull(location, "location");
        if (location.getWorld() == null) {
            throw new IllegalArgumentException("Location has no world: " + location);
        }
        return location;
    }

    private static @NotNull ScheduledTask wrap(
            io.papermc.paper.threadedregions.scheduler.@NotNull ScheduledTask task) {
        return new FoliaScheduledTask(task);
    }

    private static @Nullable ScheduledTask wrapNullable(
            io.papermc.paper.threadedregions.scheduler.@Nullable ScheduledTask task) {
        return task == null ? null : new FoliaScheduledTask(task);
    }

    /** Adapts Folia's scheduled task handle to {@link ScheduledTask}. */
    private record FoliaScheduledTask(io.papermc.paper.threadedregions.scheduler.@NotNull ScheduledTask task)
            implements ScheduledTask {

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
            return task.isRepeatingTask();
        }

        @Override
        public @NotNull Plugin getOwningPlugin() {
            return task.getOwningPlugin();
        }
    }
}
