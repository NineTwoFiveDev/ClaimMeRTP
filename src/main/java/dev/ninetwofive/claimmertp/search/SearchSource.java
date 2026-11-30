package dev.ninetwofive.claimmertp.search;

/**
 * What started a search. Lets later phases apply different cooldown / cost rules and lets diagnostics
 * tell player traffic from background work.
 */
public enum SearchSource {
    /** A player ran /rtp. */
    COMMAND,
    /** An admin sent a player. */
    ADMIN,
    /** A player used an RTP sign. */
    SIGN,
    /** A player entered an RTP zone. */
    ZONE,
    /** The biome selector GUI. */
    BIOME_SELECTOR,
    /** The location cache refilling itself. */
    CACHE_REFILL
}
