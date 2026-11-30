package dev.ninetwofive.claimmertp.safety;

import dev.ninetwofive.claimmertp.settings.SafetySettings;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.jetbrains.annotations.NotNull;

/**
 * Checks whether a block column has a safe place to stand.
 *
 * <p><b>Thread:</b> {@link #evaluate} reads blocks, so it must run on the thread that owns the column's
 * region (see {@code TaskScheduler#runAtChunk}) and the chunk must already be loaded; the finder loads it
 * asynchronously first. Each call touches only the candidate's own chunk, because candidates are kept at
 * least {@code hazard-radius} blocks from the chunk edge.</p>
 *
 * <p><b>Cost:</b> in open-sky worlds one heightmap lookup plus about {@code (2r+1)² × (headroom+1)} block
 * reads. In ceiling worlds (the Nether) or with a per-world {@code max-y}, a downward scan of at most the
 * world's height. Both are microseconds, far below a tick.</p>
 *
 * <p><b>Rules,</b> in order: the landing Y must be within the configured limits; the ground must be solid
 * and not listed in {@code unsafe-blocks} or {@code unsafe-ground}; the feet and head blocks (and any extra
 * {@code required-headroom}) must be open and not liquid or hazardous; nothing within {@code hazard-radius}
 * around the feet, head or ground may be lava or listed in {@code unsafe-blocks}; and the biome must pass
 * the water, blacklist and requested-biome filters.</p>
 */
public final class SafetyValidator {

    private final SafetySettings settings;

    /**
     * Creates a validator for one settings snapshot.
     *
     * @param settings the {@code safety} settings
     */
    public SafetyValidator(@NotNull SafetySettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Evaluates the column at {@code (x, z)}.
     *
     * @param world        the world; the chunk containing the column must be loaded
     * @param worldSettings       the world's RTP settings (for the per-world {@code max-y})
     * @param x            block X
     * @param z            block Z
     * @param targetBiomes biomes the player asked for, or empty for any
     * @return the safe spot, or the first rule it broke
     */
    public @NotNull SafetyVerdict evaluate(@NotNull World world, @NotNull WorldSettings worldSettings, int x, int z,
                                           @NotNull Set<NamespacedKey> targetBiomes) {
        int worldMin = world.getMinHeight();
        int worldMax = world.getMaxHeight() - 1;
        int headroom = settings.requiredHeadroom();

        int lowestFeet = Math.max(worldMin + 1, settings.minY().orElse(worldMin + 1));
        int highestFeet = Math.min(worldMax - headroom + 1, settings.maxY().orElse(worldMax));
        if (worldSettings.maxY().isPresent()) {
            highestFeet = Math.min(highestFeet, worldSettings.maxY().getAsInt());
        }
        if (highestFeet < lowestFeet) {
            return SafetyVerdict.reject(RejectionReason.OUT_OF_HEIGHT);
        }

        int groundY;
        boolean scanning = world.hasCeiling() || worldSettings.maxY().isPresent();
        if (scanning) {
            groundY = scanForPocket(world, x, z, lowestFeet, highestFeet, headroom + settings.ceilingClearance());
            if (groundY == Integer.MIN_VALUE) {
                return SafetyVerdict.reject(RejectionReason.NO_HEADROOM);
            }
        } else {
            groundY = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING);
            int feet = groundY + 1;
            if (feet < lowestFeet || feet > highestFeet) {
                return SafetyVerdict.reject(RejectionReason.OUT_OF_HEIGHT);
            }
        }

        Material ground = world.getType(x, groundY, z);
        if (isHazard(ground)) {
            return SafetyVerdict.reject(RejectionReason.HAZARD);
        }
        if (!ground.isSolid() || settings.unsafeGround().matches(ground)) {
            return SafetyVerdict.reject(RejectionReason.UNSAFE_GROUND);
        }
        for (int dy = 1; dy <= headroom; dy++) {
            Material space = world.getType(x, groundY + dy, z);
            if (isHazard(space)) {
                return SafetyVerdict.reject(RejectionReason.HAZARD);
            }
            if (!isOpen(space)) {
                return SafetyVerdict.reject(RejectionReason.NO_HEADROOM);
            }
        }

        int r = settings.hazardRadius();
        if (r > 0) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    for (int dy = 0; dy <= headroom; dy++) {
                        int y = groundY + dy;
                        if (y > worldMax) {
                            break;
                        }
                        if (isHazard(world.getType(x + dx, y, z + dz))) {
                            return SafetyVerdict.reject(RejectionReason.HAZARD);
                        }
                    }
                }
            }
        }

        int feetY = groundY + 1;
        Biome biome = world.getBiome(x, feetY, z);
        NamespacedKey biomeKey = biome.getKey();
        if (settings.avoidWaterBiomes() && isWaterBiome(biomeKey)) {
            return SafetyVerdict.reject(RejectionReason.WATER_BIOME);
        }
        if (settings.blacklistedBiomes().contains(biomeKey)) {
            return SafetyVerdict.reject(RejectionReason.BLACKLISTED_BIOME);
        }
        if (!targetBiomes.isEmpty() && !targetBiomes.contains(biomeKey)) {
            return SafetyVerdict.reject(RejectionReason.WRONG_BIOME);
        }

        float yaw = ThreadLocalRandom.current().nextFloat() * 360.0f - 180.0f;
        return new SafetyVerdict.Safe(new Location(world, x + 0.5, feetY, z + 0.5, yaw, 0.0f), biomeKey);
    }

    /**
     * Scans downward for the highest ground block that has {@code space} open blocks above it, with the
     * feet between {@code lowestFeet} and {@code highestFeet}.
     *
     * @return the ground Y, or {@link Integer#MIN_VALUE} if there is no such pocket
     */
    private int scanForPocket(@NotNull World world, int x, int z, int lowestFeet, int highestFeet, int space) {
        int open = 0;
        int top = Math.min(highestFeet + space - 1, world.getMaxHeight() - 1);
        for (int y = top; y >= lowestFeet - 1; y--) {
            Material type = world.getType(x, y, z);
            if (isOpen(type) && !isHazard(type)) {
                open++;
                continue;
            }
            int feet = y + 1;
            if (open >= space && type.isSolid() && feet <= highestFeet && feet >= lowestFeet) {
                return y;
            }
            open = 0;
        }
        return Integer.MIN_VALUE;
    }

    private boolean isHazard(@NotNull Material type) {
        return type == Material.LAVA || settings.unsafeBlocks().matches(type);
    }

    private static boolean isOpen(@NotNull Material type) {
        return !type.isSolid() && type != Material.WATER && type != Material.LAVA
                && type != Material.BUBBLE_COLUMN;
    }

    /**
     * Returns whether a biome key names an ocean or river biome.
     *
     * @param key the biome key
     * @return {@code true} for oceans and rivers
     */
    static boolean isWaterBiome(@NotNull NamespacedKey key) {
        String path = key.getKey();
        return path.contains("ocean") || path.contains("river");
    }
}
