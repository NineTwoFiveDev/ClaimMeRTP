package dev.ninetwofive.claimmertp.settings;

import java.util.OptionalInt;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code safety} section.
 *
 * @param avoidWaterBiomes      reject ocean and river biomes
 * @param hazardRadius          horizontal radius checked for hazards, 0..7
 * @param unsafeBlocks          blocks that must not be at, around or under the player
 * @param unsafeGround          extra blocks the player must not stand on
 * @param requiredHeadroom      open blocks needed from the feet up, at least 2
 * @param ceilingClearance      extra open blocks above the head in ceiling worlds, at least 0
 * @param minY                  lowest feet Y, or empty for the world minimum
 * @param maxY                  highest feet Y, or empty for the world maximum
 * @param blacklistedBiomes     biomes that are never used
 */
public record SafetySettings(boolean avoidWaterBiomes, int hazardRadius, @NotNull BlockMatcher unsafeBlocks,
                             @NotNull BlockMatcher unsafeGround, int requiredHeadroom, int ceilingClearance,
                             @NotNull OptionalInt minY, @NotNull OptionalInt maxY,
                             @NotNull Set<NamespacedKey> blacklistedBiomes) {

    /** Largest hazard radius; keeps every check inside the candidate's own chunk. */
    public static final int MAX_HAZARD_RADIUS = 7;

    /**
     * Copies the biome set.
     */
    public SafetySettings {
        blacklistedBiomes = Set.copyOf(blacklistedBiomes);
    }
}
