package dev.ninetwofive.claimmertp.scheduler;

import dev.ninetwofive.claimmertp.platform.ServerPlatform;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Creates the {@link TaskScheduler} that matches the running server.
 */
public final class TaskSchedulers {

    private TaskSchedulers() {
        throw new AssertionError("No instances");
    }

    /**
     * Creates a scheduler for the detected platform.
     *
     * @param plugin the owning plugin
     * @return a {@link FoliaTaskScheduler} on Folia, otherwise a {@link PaperTaskScheduler}
     */
    public static @NotNull TaskScheduler create(@NotNull Plugin plugin) {
        return create(plugin, ServerPlatform.detect());
    }

    /**
     * Creates a scheduler for an explicit platform.
     *
     * @param plugin   the owning plugin
     * @param platform the platform to target
     * @return the matching scheduler
     */
    public static @NotNull TaskScheduler create(@NotNull Plugin plugin, @NotNull ServerPlatform platform) {
        return switch (platform) {
            case FOLIA -> new FoliaTaskScheduler(plugin);
            case PAPER -> new PaperTaskScheduler(plugin);
        };
    }
}
