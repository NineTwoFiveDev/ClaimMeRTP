package dev.ninetwofive.claimmertp.zone;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A box of blocks that starts an RTP when a player walks into it. Bounds are inclusive block coordinates.
 *
 * @param name        lower-case unique name
 * @param world       world the box is in
 * @param minX        smallest X
 * @param minY        smallest Y
 * @param minZ        smallest Z
 * @param maxX        largest X
 * @param maxY        largest Y
 * @param maxZ        largest Z
 * @param targetWorld world to teleport into
 * @param biome       biome key to target, or {@code null} for any
 */
public record RtpZone(@NotNull String name, @NotNull String world, int minX, int minY, int minZ,
                      int maxX, int maxY, int maxZ, @NotNull String targetWorld, @Nullable String biome) {

    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    /**
     * Validates the name and orders the bounds.
     */
    public RtpZone {
        Objects.requireNonNull(name, "name");
        if (!isValidName(name)) {
            throw new IllegalArgumentException("invalid zone name: " + name);
        }
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(targetWorld, "targetWorld");
        int x0 = Math.min(minX, maxX);
        int y0 = Math.min(minY, maxY);
        int z0 = Math.min(minZ, maxZ);
        maxX = Math.max(minX, maxX);
        maxY = Math.max(minY, maxY);
        maxZ = Math.max(minZ, maxZ);
        minX = x0;
        minY = y0;
        minZ = z0;
    }

    /**
     * Returns whether a name is allowed: 1 to 32 of {@code a-z}, {@code 0-9}, {@code _} and {@code -}.
     *
     * @param name the name, already lower-cased
     * @return {@code true} if valid
     */
    public static boolean isValidName(@NotNull String name) {
        return NAME.matcher(name).matches();
    }

    /**
     * Normalises a name typed by an admin.
     *
     * @param raw the typed name
     * @return the lower-case name
     */
    public static @NotNull String normalise(@NotNull String raw) {
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns whether a block position lies in this zone.
     *
     * @param worldName the block's world
     * @param x         block X
     * @param y         block Y
     * @param z         block Z
     * @return {@code true} if inside
     */
    public boolean contains(@NotNull String worldName, int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ
                && world.equalsIgnoreCase(worldName);
    }

    /**
     * Returns the number of blocks in the zone.
     *
     * @return the volume
     */
    public long volume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }
}
