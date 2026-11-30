package dev.ninetwofive.claimmertp.platform;

import org.jetbrains.annotations.NotNull;

/**
 * The kind of server the plugin is running on, detected once from the classpath.
 */
public enum ServerPlatform {

    /** Folia (or a fork of it): regionized multithreading, no main thread. */
    FOLIA("Folia"),

    /** Paper or a Paper fork such as Purpur: single main thread with Paper APIs. */
    PAPER("Paper");

    private static final String FOLIA_MARKER = "io.papermc.paper.threadedregions.RegionizedServer";
    /** Paper-only API class; absent on Spigot / CraftBukkit. */
    private static final String PAPER_MARKER = "io.papermc.paper.event.player.AsyncChatEvent";

    private static volatile ServerPlatform detected;

    private final String displayName;

    ServerPlatform(@NotNull String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns a human-readable name for logs.
     *
     * @return the display name
     */
    public @NotNull String displayName() {
        return displayName;
    }

    /**
     * Detects the running platform. The result is cached after the first call.
     *
     * @return {@link #FOLIA} when Folia's regionized server class is present, otherwise {@link #PAPER}
     */
    public static @NotNull ServerPlatform detect() {
        ServerPlatform result = detected;
        if (result == null) {
            result = classExists(FOLIA_MARKER) ? FOLIA : PAPER;
            detected = result;
        }
        return result;
    }

    /**
     * Returns whether the server exposes Paper's API. ClaimMeRTP relies on native Adventure and
     * asynchronous chunk and teleport methods, so plain Spigot/CraftBukkit is not supported.
     *
     * @return {@code true} on Paper, Purpur, Folia and their forks
     */
    public static boolean isPaperCompatible() {
        return classExists(FOLIA_MARKER) || classExists(PAPER_MARKER);
    }

    private static boolean classExists(@NotNull String className) {
        try {
            Class.forName(className, false, ServerPlatform.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }
}
