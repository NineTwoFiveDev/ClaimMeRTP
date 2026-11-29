package dev.ninetwofive.claimmertp.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SearchSettingsTest {

    private static SearchSettings pacing(long initial, double multiplier, long max) {
        return new SearchSettings(8, 120, 250, initial, multiplier, max, 6, 50, false, true, 5, 30);
    }

    @Test
    void backoffGrowsAndCaps() {
        SearchSettings s = pacing(2, 2.0, 20);
        assertEquals(2, s.backoffTicks(0));
        assertEquals(4, s.backoffTicks(1));
        assertEquals(8, s.backoffTicks(2));
        assertEquals(16, s.backoffTicks(3));
        assertEquals(20, s.backoffTicks(4));
        assertEquals(20, s.backoffTicks(1000));
    }

    @Test
    void multiplierOfOneIsConstant() {
        SearchSettings s = pacing(3, 1.0, 20);
        assertEquals(3, s.backoffTicks(0));
        assertEquals(3, s.backoffTicks(50));
    }
}
