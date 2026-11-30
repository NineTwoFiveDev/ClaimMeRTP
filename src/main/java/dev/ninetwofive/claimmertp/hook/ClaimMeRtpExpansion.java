package dev.ninetwofive.claimmertp.hook;

import dev.ninetwofive.claimmertp.ClaimMeRTPPlugin;
import dev.ninetwofive.claimmertp.economy.EconomyService;
import dev.ninetwofive.claimmertp.economy.EconomyServices;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import dev.ninetwofive.claimmertp.teleport.CooldownManager;
import dev.ninetwofive.claimmertp.teleport.TeleportService;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@code %claimmertp_*%} placeholders.
 *
 * <ul>
 *   <li>{@code cooldown}: time left, or {@code placeholder.ready}</li>
 *   <li>{@code cooldown_seconds}: whole seconds left</li>
 *   <li>{@code on_cooldown}: {@code true} / {@code false}</li>
 *   <li>{@code cost}: formatted cost in the player's world, or {@code placeholder.free}</li>
 *   <li>{@code cost_raw}: the cost as a number</li>
 *   <li>{@code in_progress}: whether the player has an RTP running</li>
 *   <li>{@code world_enabled}: whether RTP works in the player's world</li>
 *   <li>{@code queue_running}, {@code queue_waiting}: search queue sizes</li>
 * </ul>
 *
 * <p>PlaceholderAPI may call this from any thread, including async chat; everything read here is
 * thread-safe. Like {@link PlaceholderApiHook}, only construct it once PlaceholderAPI is enabled.</p>
 */
public final class ClaimMeRtpExpansion extends PlaceholderExpansion {

    private final ClaimMeRTPPlugin plugin;

    /**
     * Creates the expansion.
     *
     * @param plugin the plugin
     */
    public ClaimMeRtpExpansion(@NotNull ClaimMeRTPPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public @NotNull String getIdentifier() {
        return "claimmertp";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", plugin.getPluginMeta().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer offline, @NotNull String params) {
        if (!plugin.isEnabled()) {
            return null;
        }
        String key = params.toLowerCase(Locale.ROOT);
        switch (key) {
            case "queue_running":
                return Integer.toString(plugin.search().queue().runningCount());
            case "queue_waiting":
                return Integer.toString(plugin.search().queue().waitingCount());
            default:
                break;
        }
        if (offline == null) {
            return "";
        }
        CooldownManager cooldowns = plugin.cooldowns();
        Duration remaining = cooldowns.remaining(offline.getUniqueId());
        switch (key) {
            case "cooldown":
                return remaining.isZero() ? plain("placeholder.ready", "Ready")
                        : plainText(plugin.messages().parse(plugin.messages().formatDuration(remaining)));
            case "cooldown_seconds":
                return Long.toString(remaining.toSeconds() + (remaining.toMillisPart() > 0 ? 1 : 0));
            case "on_cooldown":
                return Boolean.toString(!remaining.isZero());
            case "in_progress":
                return Boolean.toString(plugin.teleports().isBusy(offline.getUniqueId()));
            default:
                break;
        }
        Player player = offline.getPlayer();
        if (player == null) {
            return "";
        }
        RtpSettings settings = plugin.settings();
        Optional<WorldSettings> world = settings.enabledWorld(player.getWorld().getName());
        switch (key) {
            case "world_enabled":
                return Boolean.toString(world.isPresent());
            case "cost", "cost_raw": {
                double cost = world.map(ws -> TeleportService.costFor(player::hasPermission, settings.economy(), ws))
                        .orElse(0.0);
                if (key.equals("cost_raw")) {
                    return Double.toString(cost);
                }
                EconomyService economy = EconomyServices.detect(plugin.getServer());
                return cost <= 0 || !economy.isAvailable() ? plain("placeholder.free", "Free") : economy.format(cost);
            }
            default:
                return null;
        }
    }

    private @NotNull String plain(@NotNull String route, @NotNull String fallback) {
        Component rendered = plugin.messages().render(route);
        return rendered == null ? fallback : plainText(rendered);
    }

    private static @NotNull String plainText(@NotNull Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
