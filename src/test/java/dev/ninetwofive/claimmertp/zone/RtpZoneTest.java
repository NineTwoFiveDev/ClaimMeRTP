package dev.ninetwofive.claimmertp.zone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RtpZoneTest {

    @Test
    void boundsAreOrderedAndInclusive() {
        RtpZone zone = new RtpZone("spawn", "world", 10, 70, -5, 0, 64, 5, "world", null);
        assertEquals(0, zone.minX());
        assertEquals(10, zone.maxX());
        assertEquals(64, zone.minY());
        assertEquals(70, zone.maxY());
        assertTrue(zone.contains("WORLD", 0, 64, -5));
        assertTrue(zone.contains("world", 10, 70, 5));
        assertFalse(zone.contains("world", 11, 70, 5));
        assertFalse(zone.contains("world", 5, 63, 0));
        assertFalse(zone.contains("world_nether", 5, 65, 0));
        assertEquals(11L * 7 * 11, zone.volume());
    }

    @Test
    void namesAreValidated() {
        assertEquals("spawn_1", RtpZone.normalise("  Spawn_1 "));
        assertTrue(RtpZone.isValidName("a-b_c9"));
        assertFalse(RtpZone.isValidName(""));
        assertFalse(RtpZone.isValidName("has space"));
        assertFalse(RtpZone.isValidName("x".repeat(33)));
        assertThrows(IllegalArgumentException.class,
                () -> new RtpZone("Bad Name", "world", 0, 0, 0, 1, 1, 1, "world", null));
    }
}
