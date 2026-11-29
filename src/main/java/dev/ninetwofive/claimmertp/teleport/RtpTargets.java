package dev.ninetwofive.claimmertp.teleport;

import dev.ninetwofive.claimmertp.settings.RtpSettings;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves the world and biome an RTP should target. Shared by commands, signs, zones and the biome GUI
 * so every entry point applies the same rules.
 */
public final class RtpTargets {

    /** Why a biome can't be targeted. */
    public enum BiomeCheck {
        /** The biome can be targeted. */
        OK,
        /** {@code biome-selector.enabled} is off. */
        DISABLED,
        /** The server has no biome with that key. */
        UNKNOWN,
        /** The biome is in {@code safety.blacklisted-biomes}. */
        BLACKLISTED
    }

    private RtpTargets() {
    }

    /**
     * Resolves the target world for a request.
     *
     * <p>A named world must be configured, enabled and loaded. Without a name, the player's current world is
     * used if it is enabled, otherwise {@code fallback-world}.</p>
     *
     * @param settings  the settings snapshot
     * @param worlds    looks up a loaded world by name
     * @param requested the world name asked for, or {@code null} for "where I am"
     * @param current   the world the player is in
     * @return the world, or empty if none qualifies
     */
    public static @NotNull Optional<World> resolveWorld(@NotNull RtpSettings settings,
                                                        @NotNull Function<String, @Nullable World> worlds,
                                                        @Nullable String requested, @NotNull World current) {
        if (requested != null && !requested.isBlank()) {
            return enabledLoaded(settings, worlds, requested.trim());
        }
        if (settings.enabledWorld(current.getName()).isPresent()) {
            return Optional.of(current);
        }
        return settings.fallbackWorld().flatMap(name -> enabledLoaded(settings, worlds, name));
    }

    /**
     * Checks whether a biome may be targeted.
     *
     * @param settings the settings snapshot
     * @param biome    the biome key
     * @param exists   whether the server knows the biome
     * @return the result
     */
    public static @NotNull BiomeCheck checkBiome(@NotNull RtpSettings settings, @NotNull NamespacedKey biome,
                                                 @NotNull Predicate<NamespacedKey> exists) {
        if (!settings.biomeSelector().enabled()) {
            return BiomeCheck.DISABLED;
        }
        if (!exists.test(biome)) {
            return BiomeCheck.UNKNOWN;
        }
        if (settings.safety().blacklistedBiomes().contains(biome)) {
            return BiomeCheck.BLACKLISTED;
        }
        return BiomeCheck.OK;
    }

    /**
     * Returns the {@code messages.yml} route that explains a failed biome check.
     *
     * @param check a result other than {@link BiomeCheck#OK}
     * @return the route
     */
    public static @NotNull String messageRoute(@NotNull BiomeCheck check) {
        return switch (check) {
            case DISABLED -> "biome.disabled";
            case UNKNOWN -> "biome.invalid";
            case BLACKLISTED, OK -> "biome.not-allowed";
        };
    }

    private static @NotNull Optional<World> enabledLoaded(@NotNull RtpSettings settings,
                                                          @NotNull Function<String, @Nullable World> worlds,
                                                          @NotNull String name) {
        if (settings.enabledWorld(name).isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(worlds.apply(name));
    }
}
