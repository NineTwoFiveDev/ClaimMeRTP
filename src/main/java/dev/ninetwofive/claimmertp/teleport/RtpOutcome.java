package dev.ninetwofive.claimmertp.teleport;

/**
 * How an RTP request ended. The player has already been told; callers use this for follow-up such as
 * admin feedback or sign effects.
 */
public enum RtpOutcome {
    /** The player was teleported. */
    TELEPORTED,
    /** The world is not enabled for RTP. */
    WORLD_DISABLED,
    /** The player already has an RTP in progress. */
    ALREADY_ACTIVE,
    /** The player is on cooldown. */
    ON_COOLDOWN,
    /** The player can't afford it. */
    INSUFFICIENT_FUNDS,
    /**
     * A cost applies but no economy is available. No longer returned: without NineTwoFiveBanking the teleport is
     * free instead. Kept so code that switches on outcomes still compiles.
     */
    ECONOMY_UNAVAILABLE,
    /** Too many searches are queued. */
    QUEUE_FULL,
    /** No safe spot was found. */
    NOT_FOUND,
    /** The warmup was cancelled or the request was cancelled by code. */
    CANCELLED,
    /** The teleport itself failed or was cancelled by another plugin. */
    TELEPORT_FAILED,
    /** The player left before it finished. */
    PLAYER_OFFLINE,
    /** The plugin is disabling. */
    SHUTTING_DOWN
}
