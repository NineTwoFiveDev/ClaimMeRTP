package dev.ninetwofive.claimmertp.safety;

/**
 * Why a candidate location was not used. Counted per search for diagnostics.
 */
public enum RejectionReason {
    /** Outside the configured ring or too close to the world border. */
    OUTSIDE_AREA,
    /** In or within the buffer of someone else's claim. */
    CLAIMED,
    /** The chunk has never been generated and generated-chunks-only is on. */
    NOT_GENERATED,
    /** No solid, safe block to stand on. */
    UNSAFE_GROUND,
    /** Lava, fire or another configured hazard at or around the landing spot. */
    HAZARD,
    /** Not enough open space for the player. */
    NO_HEADROOM,
    /** Feet would be above or below the configured Y limits. */
    OUT_OF_HEIGHT,
    /** An ocean or river biome. */
    WATER_BIOME,
    /** A blacklisted biome. */
    BLACKLISTED_BIOME,
    /** Not one of the biomes the player asked for. */
    WRONG_BIOME,
    /** The world was unloaded while the candidate was being checked. */
    WORLD_UNLOADED,
    /** An unexpected error while loading or reading the chunk. */
    ERROR
}
