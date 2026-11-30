package dev.ninetwofive.claimmertp.settings;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The {@code cooldown} section.
 *
 * @param enabled       whether cooldowns apply
 * @param seconds       default cooldown, at least 0
 * @param onlyOnSuccess start the cooldown only after a successful teleport
 * @param persist       keep cooldowns across restarts
 * @param groups        permission-group cooldowns: {@code claimmertp.cooldown.<key>} → seconds
 */
public record CooldownSettings(boolean enabled, int seconds, boolean onlyOnSuccess, boolean persist,
                               Map<String, Integer> groups) {

    /** Permission prefix for group cooldowns. */
    public static final String GROUP_PERMISSION_PREFIX = "claimmertp.cooldown.";

    /**
     * Copies the group map.
     */
    public CooldownSettings {
        groups = Collections.unmodifiableMap(new LinkedHashMap<>(groups));
    }
}
