package dev.ninetwofive.claimmertp.teleport;

import dev.ninetwofive.claimmertp.settings.CooldownSettings;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;

/**
 * Tracks when each player may RTP again.
 *
 * <p>Cooldowns are stored as wall-clock expiry times so they survive restarts when persisted (see
 * {@link CooldownStorage}). All methods are thread-safe and O(1).</p>
 */
public final class CooldownManager {

    /** Permission that skips cooldowns entirely. */
    public static final String BYPASS_PERMISSION = "claimmertp.bypass.cooldown";

    private final Clock clock;
    private final Map<UUID, Long> expiries = new ConcurrentHashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();

    /**
     * Creates a manager using the system clock.
     */
    public CooldownManager() {
        this(Clock.systemUTC());
    }

    /**
     * Creates a manager with a custom clock, for tests.
     *
     * @param clock the clock
     */
    public CooldownManager(@NotNull Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Works out a player's cooldown length.
     *
     * <p>Order: the bypass permission gives 0; otherwise the world's override (or the global
     * {@code cooldown.seconds}) is the base, and any {@code claimmertp.cooldown.<group>} permission the
     * player has can lower it. The lowest value wins.</p>
     *
     * @param hasPermission checks one of the player's permissions
     * @param settings      the cooldown settings
     * @param world         the target world's settings
     * @return the cooldown in seconds, 0 for none
     */
    public static int cooldownSeconds(@NotNull Predicate<String> hasPermission, @NotNull CooldownSettings settings,
                                      @NotNull WorldSettings world) {
        if (!settings.enabled() || hasPermission.test(BYPASS_PERMISSION)) {
            return 0;
        }
        int seconds = world.cooldownSeconds().orElse(settings.seconds());
        for (Map.Entry<String, Integer> group : settings.groups().entrySet()) {
            if (group.getValue() < seconds
                    && hasPermission.test(CooldownSettings.GROUP_PERMISSION_PREFIX + group.getKey())) {
                seconds = group.getValue();
            }
        }
        return Math.max(0, seconds);
    }

    /**
     * Returns how long until a player may RTP again.
     *
     * @param playerId the player
     * @return the remaining time, {@link Duration#ZERO} if none
     */
    public @NotNull Duration remaining(@NotNull UUID playerId) {
        Long expiry = expiries.get(playerId);
        if (expiry == null) {
            return Duration.ZERO;
        }
        long left = expiry - clock.millis();
        if (left <= 0) {
            if (expiries.remove(playerId, expiry)) {
                dirty.set(true);
            }
            return Duration.ZERO;
        }
        return Duration.ofMillis(left);
    }

    /**
     * Starts (or replaces) a player's cooldown.
     *
     * @param playerId the player
     * @param seconds  the length; 0 or less clears it
     */
    public void start(@NotNull UUID playerId, int seconds) {
        if (seconds <= 0) {
            clear(playerId);
            return;
        }
        expiries.put(playerId, clock.millis() + seconds * 1000L);
        dirty.set(true);
    }

    /**
     * Clears a player's cooldown.
     *
     * @param playerId the player
     * @return {@code true} if the player had one
     */
    public boolean clear(@NotNull UUID playerId) {
        boolean removed = expiries.remove(playerId) != null;
        if (removed) {
            dirty.set(true);
        }
        return removed;
    }

    /**
     * Returns every unexpired cooldown as player → expiry (epoch millis), for saving.
     *
     * @return a copy of the cooldowns
     */
    public @NotNull Map<UUID, Long> snapshot() {
        long now = clock.millis();
        Map<UUID, Long> copy = new HashMap<>();
        expiries.forEach((id, expiry) -> {
            if (expiry > now) {
                copy.put(id, expiry);
            }
        });
        return copy;
    }

    /**
     * Replaces all cooldowns with loaded ones, dropping any already expired.
     *
     * @param loaded player → expiry (epoch millis)
     */
    public void load(@NotNull Map<UUID, Long> loaded) {
        long now = clock.millis();
        expiries.clear();
        loaded.forEach((id, expiry) -> {
            if (expiry != null && expiry > now) {
                expiries.put(id, expiry);
            }
        });
        dirty.set(false);
    }

    /**
     * Returns and clears the "changed since last save" flag.
     *
     * @return {@code true} if cooldowns changed since the last call
     */
    public boolean takeDirty() {
        return dirty.getAndSet(false);
    }
}
