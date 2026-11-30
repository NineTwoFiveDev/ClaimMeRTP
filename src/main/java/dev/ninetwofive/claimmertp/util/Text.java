package dev.ninetwofive.claimmertp.util;

import java.util.Locale;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * Small text helpers for player-facing output.
 */
public final class Text {

    private Text() {
        throw new AssertionError("No instances");
    }

    /**
     * Turns a key such as {@code minecraft:cherry_grove} into {@code Cherry Grove}.
     *
     * @param key the key
     * @return a readable name
     */
    public static @NotNull String displayName(@NotNull NamespacedKey key) {
        String[] words = key.getKey().split("[_/]");
        StringBuilder out = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
        }
        return out.toString();
    }
}
