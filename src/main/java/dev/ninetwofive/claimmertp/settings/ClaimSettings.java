package dev.ninetwofive.claimmertp.settings;

/**
 * The {@code claimme} section.
 *
 * @param enabled               whether claims are avoided at all
 * @param bufferChunks          empty chunks required around claims, 0..32
 * @param avoidOwnClaims        whether the requesting player's own claims are avoided too
 * @param nudgeEnabled          whether claim-blocked candidates may be moved to the frontier
 * @param nudgeWeightPercent    chance, 0..100, that a claim-blocked candidate is nudged
 * @param nudgeDistanceChunks   extra chunks past the first clear chunk, 0..32
 */
public record ClaimSettings(boolean enabled, int bufferChunks, boolean avoidOwnClaims,
                            boolean nudgeEnabled, int nudgeWeightPercent, int nudgeDistanceChunks) {

    /** Largest buffer ClaimMe's API can check in one query. */
    public static final int MAX_BUFFER_CHUNKS = 32;
}
