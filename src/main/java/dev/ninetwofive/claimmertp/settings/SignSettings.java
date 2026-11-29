package dev.ninetwofive.claimmertp.settings;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code signs} section.
 *
 * @param enabled       whether RTP signs work
 * @param createTag     first line that turns a sign into an RTP sign, compared case-insensitively
 * @param lines         MiniMessage lines written to a created sign (up to 4)
 * @param applyWarmup   sign teleports use the warmup
 * @param applyCooldown sign teleports use the cooldown
 * @param applyCost     sign teleports cost money
 */
public record SignSettings(boolean enabled, @NotNull String createTag, @NotNull List<String> lines,
                           boolean applyWarmup, boolean applyCooldown, boolean applyCost) {

    /**
     * Copies the lines.
     */
    public SignSettings {
        lines = List.copyOf(lines);
    }
}
