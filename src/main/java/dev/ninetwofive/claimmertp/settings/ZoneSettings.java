package dev.ninetwofive.claimmertp.settings;

/**
 * The {@code zones} section.
 *
 * @param enabled                whether RTP zones trigger
 * @param triggerCooldownSeconds seconds before the same player can trigger a zone again, 0..300
 * @param applyWarmup            zone teleports use the warmup
 * @param applyCooldown          zone teleports use the cooldown
 * @param applyCost              zone teleports cost money
 */
public record ZoneSettings(boolean enabled, int triggerCooldownSeconds, boolean applyWarmup, boolean applyCooldown,
                           boolean applyCost) {
}
