package dev.ninetwofive.claimmertp.settings;

import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;

/**
 * One entry of the {@code worlds} section.
 *
 * @param name           the world's name
 * @param enabled        whether players may RTP into it
 * @param useWorldSpawn  centre the search on the world spawn instead of {@code centerX/Z}
 * @param centerX        configured centre X
 * @param centerZ        configured centre Z
 * @param minRadius      inner radius in blocks, at least 0
 * @param maxRadius      outer radius in blocks, greater than {@code minRadius}
 * @param shape          ring shape
 * @param borderMargin   blocks kept clear of the world border, at least 0
 * @param cooldownSeconds per-world cooldown override, or empty for the global value
 * @param cost           per-world cost override, or empty for the global value
 * @param maxY           per-world highest feet Y (for example below the Nether roof), or empty
 */
public record WorldSettings(@NotNull String name, boolean enabled, boolean useWorldSpawn, int centerX, int centerZ,
                            int minRadius, int maxRadius, @NotNull SearchShape shape, int borderMargin,
                            @NotNull OptionalInt cooldownSeconds, @NotNull OptionalDouble cost,
                            @NotNull OptionalInt maxY) {

    /**
     * Validates non-null components.
     */
    public WorldSettings {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(cooldownSeconds, "cooldownSeconds");
        Objects.requireNonNull(cost, "cost");
        Objects.requireNonNull(maxY, "maxY");
    }
}
