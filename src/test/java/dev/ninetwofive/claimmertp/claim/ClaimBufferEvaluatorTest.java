package dev.ninetwofive.claimmertp.claim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmertp.settings.ClaimSettings;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ClaimBufferEvaluatorTest {

    private static final UUID WORLD = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final FakeClaimProvider provider = new FakeClaimProvider();

    private static ClaimSettings settings(int buffer, boolean avoidOwn, boolean nudge, int weight, int distance) {
        return new ClaimSettings(true, buffer, avoidOwn, nudge, weight, distance);
    }

    @Test
    void bufferBlocksNearbyChunks() {
        provider.claim(alice, 10, 10);
        ClaimBufferEvaluator eval = new ClaimBufferEvaluator(provider, settings(2, false, false, 0, 0));
        assertFalse(eval.isClear(WORLD, new ChunkPos(10, 10), bob));
        assertFalse(eval.isClear(WORLD, new ChunkPos(12, 12), bob), "corner of buffer");
        assertTrue(eval.isClear(WORLD, new ChunkPos(13, 10), bob));
        assertTrue(eval.isClear(WORLD, new ChunkPos(10, 7), null));
    }

    @Test
    void ownClaimsAllowedUnlessConfigured() {
        provider.claim(alice, 0, 0);
        assertTrue(new ClaimBufferEvaluator(provider, settings(1, false, false, 0, 0))
                .isClear(WORLD, new ChunkPos(1, 0), alice));
        assertFalse(new ClaimBufferEvaluator(provider, settings(1, true, false, 0, 0))
                .isClear(WORLD, new ChunkPos(1, 0), alice));
        assertFalse(new ClaimBufferEvaluator(provider, settings(1, false, false, 0, 0))
                .isClear(WORLD, new ChunkPos(1, 0), null), "background searches avoid every claim");
    }

    @Test
    void disabledOrNoopIsAlwaysClear() {
        provider.claim(alice, 0, 0);
        ClaimSettings off = new ClaimSettings(false, 2, false, false, 0, 0);
        assertTrue(new ClaimBufferEvaluator(provider, off).isClear(WORLD, new ChunkPos(0, 0), bob));
        assertTrue(new ClaimBufferEvaluator(NoopClaimProvider.INSTANCE, settings(2, false, false, 0, 0))
                .isClear(WORLD, new ChunkPos(0, 0), bob));
    }

    @Test
    void nudgeMovesAwayFromClaimsToClearChunk() {
        // A 5x5 settlement centred on (0, 0).
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                provider.claim(alice, x, z);
            }
        }
        ClaimBufferEvaluator eval = new ClaimBufferEvaluator(provider, settings(2, false, true, 100, 0));
        ChunkPos blocked = new ChunkPos(3, 0);
        assertFalse(eval.isClear(WORLD, blocked, bob));
        ChunkPos nudged = eval.nudge(WORLD, blocked, bob, new SplittableRandom(1));
        assertNotNull(nudged);
        assertTrue(eval.isClear(WORLD, nudged, bob));
        assertEquals(5, nudged.x(), "first clear chunk east of the settlement's buffer");
        assertEquals(0, nudged.z());
    }

    @Test
    void nudgeAddsExtraDistanceWhenClear() {
        provider.claim(alice, 0, 0);
        ClaimBufferEvaluator eval = new ClaimBufferEvaluator(provider, settings(1, false, true, 100, 4));
        ChunkPos nudged = eval.nudge(WORLD, new ChunkPos(0, 1), bob, new SplittableRandom(2));
        assertNotNull(nudged);
        assertEquals(new ChunkPos(0, 6), nudged);
    }

    @Test
    void nudgeGivesUpWhenEverythingIsClaimed() {
        for (int x = -80; x <= 80; x++) {
            for (int z = -80; z <= 80; z++) {
                provider.claim(alice, x, z);
            }
        }
        ClaimBufferEvaluator eval = new ClaimBufferEvaluator(provider, settings(0, false, true, 100, 0));
        assertNull(eval.nudge(WORLD, new ChunkPos(0, 0), bob, new SplittableRandom(3)));
        assertTrue(provider.calls <= ClaimBufferEvaluator.MAX_NUDGE_STEPS + 2, "bounded work: " + provider.calls);
    }

    @Test
    void shouldNudgeFollowsWeight() {
        SplittableRandom random = new SplittableRandom(4);
        ClaimBufferEvaluator never = new ClaimBufferEvaluator(provider, settings(1, false, true, 0, 0));
        ClaimBufferEvaluator always = new ClaimBufferEvaluator(provider, settings(1, false, true, 100, 0));
        ClaimBufferEvaluator half = new ClaimBufferEvaluator(provider, settings(1, false, true, 50, 0));
        int hits = 0;
        for (int i = 0; i < 10_000; i++) {
            assertFalse(never.shouldNudge(random));
            assertTrue(always.shouldNudge(random));
            if (half.shouldNudge(random)) {
                hits++;
            }
        }
        assertEquals(5000, hits, 300);
    }
}
