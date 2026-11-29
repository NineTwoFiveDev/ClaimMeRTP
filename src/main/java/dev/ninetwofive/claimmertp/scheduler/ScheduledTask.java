package dev.ninetwofive.claimmertp.scheduler;

import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * A handle to work submitted through a {@link TaskScheduler}.
 *
 * <p>This hides the difference between Bukkit's {@code BukkitTask} and Folia's
 * {@code io.papermc.paper.threadedregions.scheduler.ScheduledTask}, so callers can cancel
 * work without knowing which platform they are running on.</p>
 */
public interface ScheduledTask {

    /**
     * Cancels the task. A task that is currently executing finishes its current run, and a
     * repeating task does not run again. Cancelling an already cancelled or finished task does
     * nothing.
     */
    void cancel();

    /**
     * Returns whether {@link #cancel()} has been called, or the platform cancelled the task
     * (for example because its entity was removed).
     *
     * @return {@code true} if the task will not run again
     */
    boolean isCancelled();

    /**
     * Returns whether the task repeats until cancelled.
     *
     * @return {@code true} for timers, {@code false} for one-shot tasks
     */
    boolean isRepeating();

    /**
     * Returns the plugin that owns this task.
     *
     * @return the owning plugin
     */
    @NotNull Plugin getOwningPlugin();
}
