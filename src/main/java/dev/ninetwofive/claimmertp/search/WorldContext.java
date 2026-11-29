package dev.ninetwofive.claimmertp.search;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * World facts a search needs, captured once on the global thread so the rest of the search can run
 * off-thread without touching the {@code World}.
 *
 * @param worldId       the world's UUID
 * @param worldName     the world's name
 * @param centerX       ring centre X (world spawn or configured)
 * @param centerZ       ring centre Z
 * @param borderCenterX world border centre X
 * @param borderCenterZ world border centre Z
 * @param borderRadius  half the world border's side length
 */
public record WorldContext(@NotNull UUID worldId, @NotNull String worldName, int centerX, int centerZ,
                           double borderCenterX, double borderCenterZ, double borderRadius) {

    /**
     * Validates components.
     */
    public WorldContext {
        Objects.requireNonNull(worldId, "worldId");
        Objects.requireNonNull(worldName, "worldName");
    }

    /**
     * Returns whether a block column is inside the border with at least {@code margin} blocks to spare.
     *
     * @param x      block X
     * @param z      block Z
     * @param margin blocks to keep from the border
     * @return {@code true} if the column is far enough inside
     */
    public boolean insideBorder(int x, int z, int margin) {
        double limit = borderRadius - margin;
        return Math.abs(x + 0.5 - borderCenterX) <= limit && Math.abs(z + 0.5 - borderCenterZ) <= limit;
    }
}
