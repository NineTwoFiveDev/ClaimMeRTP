package dev.ninetwofive.claimmertp.config;

import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Expands third-party placeholders (for example PlaceholderAPI's {@code %player_name%}) in a raw
 * message before it is parsed as MiniMessage.
 */
@FunctionalInterface
public interface PlaceholderProcessor {

    /** A processor that returns its input unchanged. */
    PlaceholderProcessor NONE = (player, text) -> text;

    /**
     * Expands placeholders for a player.
     *
     * @param player the player the message is for
     * @param text   the raw MiniMessage string
     * @return the expanded string, never {@code null}
     */
    @NotNull String apply(@NotNull Player player, @NotNull String text);
}
