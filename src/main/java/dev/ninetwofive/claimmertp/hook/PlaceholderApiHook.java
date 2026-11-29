package dev.ninetwofive.claimmertp.hook;

import dev.ninetwofive.claimmertp.config.PlaceholderProcessor;
import dev.ninetwofive.claimmertp.ClaimMeRTPPlugin;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Bridges PlaceholderAPI into ClaimMeRTP's message pipeline.
 *
 * <p>This class references PlaceholderAPI types directly, so it must only be instantiated after
 * the plugin manager reports {@value #PLUGIN_NAME} as enabled.</p>
 */
public final class PlaceholderApiHook implements PlaceholderProcessor {

    /** Plugin name used for detection. */
    public static final String PLUGIN_NAME = "PlaceholderAPI";

    /**
     * Creates the hook. Only call this after confirming PlaceholderAPI is enabled, otherwise the
     * first expansion fails with {@link NoClassDefFoundError}.
     */
    public PlaceholderApiHook() {
    }

    @Override
    public @NotNull String apply(@NotNull Player player, @NotNull String text) {
        if (text.indexOf('%') < 0) {
            return text;
        }
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    /**
     * Registers the {@code %claimmertp_*%} expansion. Only call this after confirming PlaceholderAPI is enabled.
     *
     * @param plugin the plugin
     * @return an action that unregisters it, or {@code null} if PlaceholderAPI refused it
     */
    public static @Nullable Runnable registerExpansion(@NotNull ClaimMeRTPPlugin plugin) {
        ClaimMeRtpExpansion expansion = new ClaimMeRtpExpansion(plugin);
        return expansion.register() ? expansion::unregister : null;
    }
}
