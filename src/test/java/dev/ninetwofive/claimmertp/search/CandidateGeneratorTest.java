package dev.ninetwofive.claimmertp.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmertp.settings.SearchShape;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CandidateGeneratorTest {

    private static final UUID WORLD = UUID.randomUUID();

    private static WorldSettings world(SearchShape shape, int min, int max, int margin) {
        return new WorldSettings("world", true, false, 100, -200, min, max, shape, margin,
                OptionalInt.empty(), OptionalDouble.empty(), OptionalInt.empty());
    }

    private static WorldContext context(double borderRadius) {
        return new WorldContext(WORLD, "world", 100, -200, 0, 0, borderRadius);
    }

    @Test
    void circleStaysInRing() {
        CandidateGenerator generator = new CandidateGenerator(world(SearchShape.CIRCLE, 500, 2000, 0), context(1e7), 1);
        SplittableRandom random = new SplittableRandom(1);
        double sumSquared = 0;
        int n = 20_000;
        for (int i = 0; i < n; i++) {
            BlockColumn c = generator.next(random);
            assertNotNull(c);
            double d = Math.hypot(c.x() - 100, c.z() + 200);
            assertTrue(d >= 500 - 16 && d <= 2000 + 16, "distance " + d);
            sumSquared += d * d;
        }
        // Uniform over the annulus: E[d²] = (min² + max²) / 2.
        double expected = (500.0 * 500 + 2000.0 * 2000) / 2;
        assertEquals(expected, sumSquared / n, expected * 0.03);
    }

    @Test
    void squareStaysInRing() {
        CandidateGenerator generator = new CandidateGenerator(world(SearchShape.SQUARE, 1000, 1200, 0), context(1e7), 0);
        SplittableRandom random = new SplittableRandom(2);
        int[] sides = new int[4];
        for (int i = 0; i < 10_000; i++) {
            BlockColumn c = generator.next(random);
            assertNotNull(c);
            int dx = c.x() - 100;
            int dz = c.z() + 200;
            int cheb = Math.max(Math.abs(dx), Math.abs(dz));
            assertTrue(cheb >= 1000 - 1 && cheb <= 1200 + 1, "chebyshev " + cheb);
            sides[Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? 0 : 1) : (dz > 0 ? 2 : 3)]++;
        }
        for (int side : sides) {
            assertEquals(2500, side, 250, "each side gets about a quarter");
        }
    }

    @Test
    void keepsColumnsAwayFromChunkEdges() {
        CandidateGenerator generator = new CandidateGenerator(world(SearchShape.CIRCLE, 0, 5000, 0), context(1e7), 3);
        SplittableRandom random = new SplittableRandom(3);
        for (int i = 0; i < 5000; i++) {
            BlockColumn c = generator.next(random);
            assertNotNull(c);
            assertTrue((c.x() & 15) >= 3 && (c.x() & 15) <= 12, "x offset " + (c.x() & 15));
            assertTrue((c.z() & 15) >= 3 && (c.z() & 15) <= 12, "z offset " + (c.z() & 15));
        }
    }

    @Test
    void respectsWorldBorderAndMargin() {
        CandidateGenerator generator = new CandidateGenerator(world(SearchShape.CIRCLE, 0, 3000, 64), context(1000), 1);
        SplittableRandom random = new SplittableRandom(4);
        int found = 0;
        for (int i = 0; i < 5000; i++) {
            BlockColumn c = generator.next(random);
            if (c != null) {
                found++;
                assertTrue(Math.abs(c.x() + 0.5) <= 1000 - 64 && Math.abs(c.z() + 0.5) <= 1000 - 64);
            }
        }
        assertTrue(found > 0);
    }

    @Test
    void returnsNullWhenRingIsOutsideBorder() {
        CandidateGenerator generator = new CandidateGenerator(world(SearchShape.CIRCLE, 5000, 6000, 0), context(500), 1);
        assertNull(generator.next(new SplittableRandom(5)));
    }

    @Test
    void acceptsRejectsColumnsOutsideRing() {
        CandidateGenerator generator = new CandidateGenerator(world(SearchShape.CIRCLE, 500, 1000, 0), context(1e7), 1);
        assertTrue(generator.accepts(new BlockColumn(100 + 700, -200)));
        assertFalse(generator.accepts(new BlockColumn(100 + 2000, -200)));
        assertFalse(generator.accepts(new BlockColumn(100 + 100, -200)));
    }

    @Test
    void moveToKeepsOffsetWithinChunk() {
        BlockColumn column = new BlockColumn(37, -5);
        BlockColumn moved = column.moveTo(new dev.ninetwofive.claimmertp.claim.ChunkPos(-3, 4));
        assertEquals(-3, moved.x() >> 4);
        assertEquals(4, moved.z() >> 4);
        assertEquals(37 & 15, moved.x() & 15);
        assertEquals(-5 & 15, moved.z() & 15);
    }
}
