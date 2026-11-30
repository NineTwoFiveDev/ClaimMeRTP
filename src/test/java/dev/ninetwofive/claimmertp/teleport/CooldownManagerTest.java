package dev.ninetwofive.claimmertp.teleport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmertp.settings.CooldownSettings;
import dev.ninetwofive.claimmertp.settings.SearchShape;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CooldownManagerTest {

    /** A clock tests can move forward. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MutableClock clock = new MutableClock();
    private final CooldownManager manager = new CooldownManager(clock);
    private final UUID player = UUID.randomUUID();

    private static WorldSettings world(OptionalInt cooldown) {
        return new WorldSettings("w", true, true, 0, 0, 0, 100, SearchShape.CIRCLE, 0, cooldown,
                OptionalDouble.empty(), OptionalInt.empty());
    }

    private static CooldownSettings settings(boolean enabled) {
        Map<String, Integer> groups = new LinkedHashMap<>();
        groups.put("vip", 120);
        groups.put("mvp", 30);
        return new CooldownSettings(enabled, 300, true, true, groups);
    }

    @Test
    void cooldownLengthFollowsPermissions() {
        WorldSettings normal = world(OptionalInt.empty());
        assertEquals(300, CooldownManager.cooldownSeconds(p -> false, settings(true), normal));
        assertEquals(120, CooldownManager.cooldownSeconds(Set.of("claimmertp.cooldown.vip")::contains, settings(true), normal));
        assertEquals(30, CooldownManager.cooldownSeconds(
                Set.of("claimmertp.cooldown.vip", "claimmertp.cooldown.mvp")::contains, settings(true), normal),
                "lowest matching group wins");
        assertEquals(0, CooldownManager.cooldownSeconds(Set.of(CooldownManager.BYPASS_PERMISSION)::contains,
                settings(true), normal));
        assertEquals(0, CooldownManager.cooldownSeconds(p -> false, settings(false), normal));
    }

    @Test
    void worldOverrideIsTheBaseAndGroupsCanLowerIt() {
        WorldSettings shortWorld = world(OptionalInt.of(60));
        assertEquals(60, CooldownManager.cooldownSeconds(p -> false, settings(true), shortWorld));
        assertEquals(60, CooldownManager.cooldownSeconds(Set.of("claimmertp.cooldown.vip")::contains,
                settings(true), shortWorld), "vip (120) does not raise it");
        assertEquals(30, CooldownManager.cooldownSeconds(Set.of("claimmertp.cooldown.mvp")::contains,
                settings(true), shortWorld));
    }

    @Test
    void remainingCountsDownAndExpires() {
        assertEquals(Duration.ZERO, manager.remaining(player));
        manager.start(player, 10);
        assertEquals(Duration.ofSeconds(10), manager.remaining(player));
        clock.advance(Duration.ofSeconds(4));
        assertEquals(Duration.ofSeconds(6), manager.remaining(player));
        clock.advance(Duration.ofSeconds(6));
        assertEquals(Duration.ZERO, manager.remaining(player));
        assertTrue(manager.snapshot().isEmpty());
    }

    @Test
    void clearAndZeroStartRemove() {
        manager.start(player, 10);
        assertTrue(manager.clear(player));
        assertFalse(manager.clear(player));
        manager.start(player, 10);
        manager.start(player, 0);
        assertEquals(Duration.ZERO, manager.remaining(player));
    }

    @Test
    void snapshotLoadRoundTripDropsExpired() {
        UUID other = UUID.randomUUID();
        manager.start(player, 100);
        manager.start(other, 5);
        assertTrue(manager.takeDirty());
        assertFalse(manager.takeDirty());
        Map<UUID, Long> saved = manager.snapshot();
        assertEquals(2, saved.size());

        CooldownManager restored = new CooldownManager(clock);
        clock.advance(Duration.ofSeconds(10));
        restored.load(saved);
        assertEquals(Duration.ofSeconds(90), restored.remaining(player));
        assertEquals(Duration.ZERO, restored.remaining(other));
        assertFalse(restored.takeDirty());
    }
}
