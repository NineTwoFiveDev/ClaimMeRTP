package dev.ninetwofive.claimmertp.search;

import dev.ninetwofive.claimmertp.settings.SearchShape;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.util.Objects;
import java.util.random.RandomGenerator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Draws random landing columns uniformly over the ring between {@code min-radius} and {@code max-radius}.
 *
 * <p>Pure arithmetic: no Bukkit calls, safe from any thread. Columns are pulled at least
 * {@code edgeMargin} blocks away from their chunk's edges, so the safety check around a column never
 * reads a neighbouring chunk (which on Folia may belong to another region).</p>
 */
public final class CandidateGenerator {

    /** Draws per {@link #next} call before reporting that the ring lies outside the world border. */
    static final int DRAWS_PER_CALL = 8;

    private final WorldSettings world;
    private final WorldContext context;
    private final int edgeMargin;

    /**
     * Creates a generator.
     *
     * @param world      the world's RTP settings
     * @param context    captured world facts
     * @param edgeMargin blocks to keep from chunk edges, 0..7
     */
    public CandidateGenerator(@NotNull WorldSettings world, @NotNull WorldContext context, int edgeMargin) {
        this.world = Objects.requireNonNull(world, "world");
        this.context = Objects.requireNonNull(context, "context");
        this.edgeMargin = Math.clamp(edgeMargin, 0, 7);
    }

    /**
     * Draws a column inside the ring and the world border.
     *
     * @param random the random source
     * @return a column, or {@code null} if {@value #DRAWS_PER_CALL} draws all fell outside the border
     */
    public @Nullable BlockColumn next(@NotNull RandomGenerator random) {
        for (int i = 0; i < DRAWS_PER_CALL; i++) {
            BlockColumn column = draw(random);
            if (accepts(column)) {
                return column;
            }
        }
        return null;
    }

    /**
     * Returns whether a column (for example one moved by a frontier nudge) is still inside the ring and
     * border, with its chunk-edge margin applied.
     *
     * @param column the column
     * @return {@code true} if usable
     */
    public boolean accepts(@NotNull BlockColumn column) {
        if (!context.insideBorder(column.x(), column.z(), world.borderMargin())) {
            return false;
        }
        long dx = (long) column.x() - context.centerX();
        long dz = (long) column.z() - context.centerZ();
        if (world.shape() == SearchShape.SQUARE) {
            long d = Math.max(Math.abs(dx), Math.abs(dz));
            return d >= world.minRadius() - 16L && d <= world.maxRadius();
        }
        double d = Math.sqrt((double) dx * dx + (double) dz * dz);
        return d >= world.minRadius() - 16.0 && d <= world.maxRadius();
    }

    /**
     * Moves a column inside its chunk so it is at least {@link #edgeMargin} blocks from every edge.
     *
     * @param column the column
     * @return the adjusted column in the same chunk
     */
    public @NotNull BlockColumn withEdgeMargin(@NotNull BlockColumn column) {
        int lo = edgeMargin;
        int hi = 15 - edgeMargin;
        int x = (column.x() & ~15) | Math.clamp(column.x() & 15, lo, hi);
        int z = (column.z() & ~15) | Math.clamp(column.z() & 15, lo, hi);
        return new BlockColumn(x, z);
    }

    private @NotNull BlockColumn draw(@NotNull RandomGenerator random) {
        double min = world.minRadius();
        double max = world.maxRadius();
        // Ring area grows with distance, so sample distance with density ∝ d for a uniform result.
        double distance = Math.sqrt(random.nextDouble() * (max * max - min * min) + min * min);
        double dx;
        double dz;
        if (world.shape() == SearchShape.SQUARE) {
            // A uniform point on the perimeter of the square at Chebyshev distance `distance`.
            double along = random.nextDouble() * 2.0 * distance - distance;
            switch (random.nextInt(4)) {
                case 0 -> { dx = along; dz = -distance; }
                case 1 -> { dx = distance; dz = along; }
                case 2 -> { dx = along; dz = distance; }
                default -> { dx = -distance; dz = along; }
            }
        } else {
            double angle = random.nextDouble() * Math.PI * 2.0;
            dx = Math.cos(angle) * distance;
            dz = Math.sin(angle) * distance;
        }
        BlockColumn raw = new BlockColumn(context.centerX() + (int) Math.floor(dx),
                context.centerZ() + (int) Math.floor(dz));
        return withEdgeMargin(raw);
    }
}
