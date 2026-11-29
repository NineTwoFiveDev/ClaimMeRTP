package dev.ninetwofive.claimmertp.teleport;

import org.jetbrains.annotations.Nullable;

/**
 * Why a warmup ended early.
 */
public enum WarmupCancelReason {
    /** The player moved too far. */
    MOVED("warmup.cancelled-move"),
    /** The player took damage. */
    DAMAGED("warmup.cancelled-damage"),
    /** The player left the server. */
    QUIT("warmup.cancelled-quit"),
    /** The search behind the warmup failed, or code cancelled it; the caller explains why. */
    ABORTED(null),
    /** The plugin is disabling. */
    SHUTDOWN(null);

    private final @Nullable String messageRoute;

    WarmupCancelReason(@Nullable String messageRoute) {
        this.messageRoute = messageRoute;
    }

    /**
     * Returns the messages.yml route shown to the player, if any.
     *
     * @return the route, or {@code null} for reasons the caller reports itself
     */
    public @Nullable String messageRoute() {
        return messageRoute;
    }
}
