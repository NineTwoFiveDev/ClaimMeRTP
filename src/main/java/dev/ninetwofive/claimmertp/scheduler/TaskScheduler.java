package dev.ninetwofive.claimmertp.scheduler;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The single entry point for all scheduled and thread-sensitive work in ClaimMeRTP.
 *
 * <p>Nothing else in the plugin may touch {@code Bukkit.getScheduler()} or Folia's schedulers
 * directly. Work is routed to one of four contexts:</p>
 * <ul>
 *   <li><b>Global</b> – server-wide state that is not tied to a location (world time, global
 *       bookkeeping). On Paper this is the main thread; on Folia it is the global region.</li>
 *   <li><b>Region</b> – anything that reads or writes blocks or chunks at a location. On Folia
 *       the task runs on the thread that owns that region.</li>
 *   <li><b>Entity</b> – anything that reads or mutates an entity (including players). On Folia
 *       the task follows the entity across regions, and a {@code retired} callback runs if the
 *       entity is removed before the task can execute.</li>
 *   <li><b>Async</b> – work that must never touch world state: I/O, maths, database calls.</li>
 * </ul>
 *
 * <p>Delays and periods for synchronous contexts are in server ticks. Folia rejects a delay of
 * zero for delayed tasks, so every implementation clamps delays and periods to at least one
 * tick. Async delays use wall-clock {@link Duration}s.</p>
 *
 * <p>Implementations are thread-safe: every method may be called from any thread.</p>
 */
public interface TaskScheduler {

    // ------------------------------------------------------------------ global

    /**
     * Runs a task on the global context as soon as possible.
     *
     * @param task the work to run
     * @return a handle to the scheduled task
     */
    @NotNull ScheduledTask runGlobal(@NotNull Runnable task);

    /**
     * Runs a task on the global context after a delay.
     *
     * @param task       the work to run
     * @param delayTicks delay in ticks, clamped to at least 1
     * @return a handle to the scheduled task
     */
    @NotNull ScheduledTask runGlobalLater(@NotNull Runnable task, long delayTicks);

    /**
     * Runs a task repeatedly on the global context.
     *
     * @param task        the work to run
     * @param delayTicks  initial delay in ticks, clamped to at least 1
     * @param periodTicks period in ticks, clamped to at least 1
     * @return a handle to the scheduled task
     */
    @NotNull ScheduledTask runGlobalTimer(@NotNull Runnable task, long delayTicks, long periodTicks);

    // ------------------------------------------------------------------ region

    /**
     * Runs a task on the thread that owns the region containing {@code location}.
     *
     * @param location a location with a non-null world
     * @param task     the work to run
     * @return a handle to the scheduled task
     * @throws IllegalArgumentException if the location has no world
     */
    @NotNull ScheduledTask runAtLocation(@NotNull Location location, @NotNull Runnable task);

    /**
     * Runs a task on the region owning {@code location} after a delay.
     *
     * @param location   a location with a non-null world
     * @param task       the work to run
     * @param delayTicks delay in ticks, clamped to at least 1
     * @return a handle to the scheduled task
     * @throws IllegalArgumentException if the location has no world
     */
    @NotNull ScheduledTask runAtLocationLater(@NotNull Location location, @NotNull Runnable task, long delayTicks);

    /**
     * Runs a task repeatedly on the region owning {@code location}.
     *
     * @param location    a location with a non-null world
     * @param task        the work to run
     * @param delayTicks  initial delay in ticks, clamped to at least 1
     * @param periodTicks period in ticks, clamped to at least 1
     * @return a handle to the scheduled task
     * @throws IllegalArgumentException if the location has no world
     */
    @NotNull ScheduledTask runAtLocationTimer(@NotNull Location location, @NotNull Runnable task,
                                              long delayTicks, long periodTicks);

    /**
     * Runs a task on the region owning the given chunk.
     *
     * @param world  the world
     * @param chunkX chunk X coordinate (block X &gt;&gt; 4)
     * @param chunkZ chunk Z coordinate (block Z &gt;&gt; 4)
     * @param task   the work to run
     * @return a handle to the scheduled task
     */
    @NotNull ScheduledTask runAtChunk(@NotNull World world, int chunkX, int chunkZ, @NotNull Runnable task);

    // ------------------------------------------------------------------ entity

    /**
     * Runs a task on the thread that currently owns {@code entity}.
     *
     * @param entity  the entity to follow
     * @param task    the work to run while the entity is valid
     * @param retired run instead of {@code task} if the entity is removed first; may be {@code null}
     * @return a handle, or {@code null} if the entity was already removed and nothing was scheduled
     *         (in that case {@code retired} is not called)
     */
    @Nullable ScheduledTask runAtEntity(@NotNull Entity entity, @NotNull Runnable task, @Nullable Runnable retired);

    /**
     * Runs a task on the thread owning {@code entity} after a delay.
     *
     * @param entity     the entity to follow
     * @param task       the work to run while the entity is valid
     * @param retired    run instead of {@code task} if the entity is removed first; may be {@code null}
     * @param delayTicks delay in ticks, clamped to at least 1
     * @return a handle, or {@code null} if the entity was already removed
     */
    @Nullable ScheduledTask runAtEntityLater(@NotNull Entity entity, @NotNull Runnable task,
                                             @Nullable Runnable retired, long delayTicks);

    /**
     * Runs a task repeatedly on the thread owning {@code entity}. The timer stops by itself
     * when the entity is removed, after which {@code retired} runs once.
     *
     * @param entity      the entity to follow
     * @param task        the work to run while the entity is valid
     * @param retired     run once if the entity is removed; may be {@code null}
     * @param delayTicks  initial delay in ticks, clamped to at least 1
     * @param periodTicks period in ticks, clamped to at least 1
     * @return a handle, or {@code null} if the entity was already removed
     */
    @Nullable ScheduledTask runAtEntityTimer(@NotNull Entity entity, @NotNull Runnable task,
                                             @Nullable Runnable retired, long delayTicks, long periodTicks);

    // ------------------------------------------------------------------ async

    /**
     * Runs a task off the server thread(s) as soon as possible. The task must not access
     * worlds, chunks, blocks or entities.
     *
     * @param task the work to run
     * @return a handle to the scheduled task
     */
    @NotNull ScheduledTask runAsync(@NotNull Runnable task);

    /**
     * Runs a task off the server thread(s) after a delay.
     *
     * @param task  the work to run
     * @param delay the delay; zero or negative runs as soon as possible
     * @return a handle to the scheduled task
     */
    @NotNull ScheduledTask runAsyncLater(@NotNull Runnable task, @NotNull Duration delay);

    /**
     * Runs a task repeatedly off the server thread(s).
     *
     * @param task   the work to run
     * @param delay  the initial delay; zero or negative starts as soon as possible
     * @param period the period between runs; must be positive
     * @return a handle to the scheduled task
     * @throws IllegalArgumentException if {@code period} is not positive
     */
    @NotNull ScheduledTask runAsyncTimer(@NotNull Runnable task, @NotNull Duration delay, @NotNull Duration period);

    // ------------------------------------------------------------------ thread checks

    /**
     * Returns whether the current thread may safely access the region containing {@code location}.
     *
     * @param location a location with a non-null world
     * @return {@code true} if the caller owns that region
     */
    boolean isOwnedByCurrentRegion(@NotNull Location location);

    /**
     * Returns whether the current thread may safely access {@code entity}.
     *
     * @param entity the entity
     * @return {@code true} if the caller owns that entity
     */
    boolean isOwnedByCurrentRegion(@NotNull Entity entity);

    /**
     * Returns whether the current thread is the global context's thread.
     *
     * @return {@code true} on the Paper main thread or the Folia global region thread
     */
    boolean isGlobalThread();

    /**
     * Returns whether this scheduler is backed by Folia's regionized threading.
     *
     * @return {@code true} on Folia
     */
    boolean isRegionized();

    // ------------------------------------------------------------------ cancellation

    /**
     * Cancels every global and async task this scheduler submitted for the plugin. Region and
     * entity tasks are cancelled by the server when the plugin disables.
     */
    void cancelAll();

    // ------------------------------------------------------------------ helpers built on the primitives

    /**
     * Computes a value on the region owning {@code location}. If the caller already owns the
     * region, the supplier runs immediately on the calling thread.
     *
     * @param location a location with a non-null world
     * @param supplier the computation; must not return {@code null} unless {@code T} allows it
     * @param <T>      the result type
     * @return a future completed on the region thread, or exceptionally if the supplier throws
     */
    default <T> @NotNull CompletableFuture<T> supplyAtLocation(@NotNull Location location,
                                                               @NotNull Supplier<T> supplier) {
        if (isOwnedByCurrentRegion(location)) {
            return completeNow(supplier);
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        runAtLocation(location, () -> completeFrom(future, supplier));
        return future;
    }

    /**
     * Computes a value on the thread owning {@code entity}. If the caller already owns the entity,
     * the supplier runs immediately on the calling thread.
     *
     * @param entity   the entity
     * @param supplier the computation
     * @param <T>      the result type
     * @return a future completed on the entity's thread, or exceptionally with
     *         {@link EntityRetiredException} if the entity is removed first
     */
    default <T> @NotNull CompletableFuture<T> supplyAtEntity(@NotNull Entity entity, @NotNull Supplier<T> supplier) {
        if (isOwnedByCurrentRegion(entity)) {
            return completeNow(supplier);
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        ScheduledTask scheduled = runAtEntity(entity, () -> completeFrom(future, supplier),
                () -> future.completeExceptionally(new EntityRetiredException(entity)));
        if (scheduled == null) {
            future.completeExceptionally(new EntityRetiredException(entity));
        }
        return future;
    }

    /**
     * Computes a value on the global context. If the caller is already on the global thread, the
     * supplier runs immediately.
     *
     * @param supplier the computation
     * @param <T>      the result type
     * @return a future completed on the global thread, or exceptionally if the supplier throws
     */
    default <T> @NotNull CompletableFuture<T> supplyGlobal(@NotNull Supplier<T> supplier) {
        if (isGlobalThread()) {
            return completeNow(supplier);
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        runGlobal(() -> completeFrom(future, supplier));
        return future;
    }

    /**
     * Computes a value on the region owning a chunk. If the caller already owns that region, the
     * supplier runs immediately.
     *
     * @param world    the world
     * @param chunkX   chunk X
     * @param chunkZ   chunk Z
     * @param supplier the computation
     * @param <T>      the result type
     * @return a future completed on the region thread, or exceptionally if the supplier throws
     */
    default <T> @NotNull CompletableFuture<T> supplyAtChunk(@NotNull World world, int chunkX, int chunkZ,
                                                            @NotNull Supplier<T> supplier) {
        Location center = new Location(world, (chunkX << 4) + 8, world.getMinHeight(), (chunkZ << 4) + 8);
        if (isOwnedByCurrentRegion(center)) {
            return completeNow(supplier);
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        runAtChunk(world, chunkX, chunkZ, () -> completeFrom(future, supplier));
        return future;
    }

    /**
     * Computes a value off the server thread(s).
     *
     * @param supplier the computation; must not access world state
     * @param <T>      the result type
     * @return a future completed on an async worker thread
     */
    default <T> @NotNull CompletableFuture<T> supplyAsync(@NotNull Supplier<T> supplier) {
        CompletableFuture<T> future = new CompletableFuture<>();
        runAsync(() -> completeFrom(future, supplier));
        return future;
    }

    /**
     * Teleports an entity using Paper's asynchronous, chunk-loading teleport, invoked from the
     * thread that owns the entity so it is safe on Folia.
     *
     * @param entity the entity to move
     * @param target the destination, with a non-null world
     * @param cause  the teleport cause passed to events
     * @return a future completing with {@code true} if the teleport succeeded, {@code false} if it
     *         was cancelled by another plugin or the entity was removed first
     */
    default @NotNull CompletableFuture<Boolean> teleport(@NotNull Entity entity, @NotNull Location target,
                                                         PlayerTeleportEvent.@NotNull TeleportCause cause) {
        if (target.getWorld() == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Teleport target has no world"));
        }
        Location destination = target.clone();
        return supplyAtEntity(entity, () -> entity.teleportAsync(destination, cause))
                .thenCompose(Function.identity())
                .handle((success, error) -> {
                    if (error == null) {
                        return success;
                    }
                    Throwable root = error instanceof CompletionException && error.getCause() != null
                            ? error.getCause() : error;
                    if (root instanceof EntityRetiredException) {
                        return Boolean.FALSE;
                    }
                    throw new CompletionException(root);
                });
    }

    private static <T> @NotNull CompletableFuture<T> completeNow(@NotNull Supplier<T> supplier) {
        try {
            return CompletableFuture.completedFuture(supplier.get());
        } catch (Throwable error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private static <T> void completeFrom(@NotNull CompletableFuture<T> future, @NotNull Supplier<T> supplier) {
        try {
            future.complete(supplier.get());
        } catch (Throwable error) {
            future.completeExceptionally(error);
        }
    }
}
