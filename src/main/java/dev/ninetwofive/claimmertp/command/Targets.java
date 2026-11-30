package dev.ninetwofive.claimmertp.command;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.teleport.RtpTargets;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.permissions.Permissible;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * World and biome lookups for commands, telling the sender what went wrong.
 */
final class Targets {

    /** Prefix of the per-world permission. */
    static final String WORLD_PERMISSION_PREFIX = "claimmertp.world.";

    private final Server server;
    private final Messages messages;
    private final Predicate<NamespacedKey> biomeExists;

    Targets(@NotNull Server server, @NotNull Messages messages, @NotNull Predicate<NamespacedKey> biomeExists) {
        this.server = Objects.requireNonNull(server, "server");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.biomeExists = Objects.requireNonNull(biomeExists, "biomeExists");
    }

    /**
     * Returns whether someone may RTP into a world other than the one they're in.
     */
    static boolean mayTarget(@NotNull Permissible who, @NotNull World world) {
        return who.hasPermission(WORLD_PERMISSION_PREFIX + world.getName().toLowerCase(Locale.ROOT))
                || who.hasPermission(WORLD_PERMISSION_PREFIX + "*");
    }

    /**
     * Resolves a world.
     *
     * @param settings   the settings snapshot
     * @param feedback   who to tell about problems
     * @param requested  the typed world name, or {@code null} for the current / fallback world
     * @param current    the world the teleported player is in
     * @param permission whose world permission to check for a named world, or {@code null} to skip
     * @return the world, or {@code null} after telling {@code feedback} why not
     */
    @Nullable World world(@NotNull RtpSettings settings, @NotNull Audience feedback, @Nullable String requested,
                          @NotNull World current, @Nullable Permissible permission) {
        if (requested == null) {
            World resolved = RtpTargets.resolveWorld(settings, server::getWorld, null, current).orElse(null);
            if (resolved == null) {
                messages.send(feedback, "rtp.world-disabled", Placeholder.unparsed("world", current.getName()));
            }
            return resolved;
        }
        World world = server.getWorld(requested);
        if (world == null) {
            messages.send(feedback, "rtp.world-not-found", Placeholder.unparsed("world", requested));
            return null;
        }
        if (settings.enabledWorld(world.getName()).isEmpty()) {
            messages.send(feedback, "rtp.world-disabled", Placeholder.unparsed("world", world.getName()));
            return null;
        }
        if (permission != null && !world.equals(current) && !mayTarget(permission, world)) {
            messages.send(feedback, "rtp.no-world-permission", Placeholder.unparsed("world", world.getName()));
            return null;
        }
        return world;
    }

    /**
     * Resolves typed biome text.
     *
     * @param settings the settings snapshot
     * @param feedback who to tell about problems
     * @param raw      the text, or {@code null} for any biome
     * @return the biomes to target (empty for any), or {@code null} after telling {@code feedback} why not
     */
    @Nullable Set<NamespacedKey> biomes(@NotNull RtpSettings settings, @NotNull Audience feedback, @Nullable String raw) {
        if (raw == null) {
            return Set.of();
        }
        NamespacedKey key = RtpSettings.biomeKey(raw);
        RtpTargets.BiomeCheck check = key == null ? RtpTargets.BiomeCheck.UNKNOWN
                : RtpTargets.checkBiome(settings, key, biomeExists);
        if (check != RtpTargets.BiomeCheck.OK) {
            messages.send(feedback, RtpTargets.messageRoute(check), Placeholder.unparsed("biome", raw));
            return null;
        }
        return Set.of(key);
    }

    /**
     * Returns whether text names an existing biome.
     */
    boolean isBiome(@NotNull String raw) {
        NamespacedKey key = RtpSettings.biomeKey(raw);
        return key != null && biomeExists.test(key);
    }
}
