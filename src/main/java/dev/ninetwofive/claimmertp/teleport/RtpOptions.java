package dev.ninetwofive.claimmertp.teleport;

import dev.ninetwofive.claimmertp.search.SearchSource;
import java.util.Objects;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;

/**
 * How a single RTP should behave. Signs, zones and admin sends switch individual rules off.
 *
 * @param world         the target world
 * @param biomes        biomes to land in, or empty for any
 * @param source        what started the request
 * @param applyWarmup   use the warmup (subject to the bypass permission)
 * @param applyCooldown check and start the cooldown (subject to the bypass permission)
 * @param applyCost     charge the cost (subject to the bypass permission)
 */
public record RtpOptions(@NotNull World world, @NotNull Set<NamespacedKey> biomes, @NotNull SearchSource source,
                         boolean applyWarmup, boolean applyCooldown, boolean applyCost) {

    /**
     * Validates and copies components.
     */
    public RtpOptions {
        Objects.requireNonNull(world, "world");
        biomes = Set.copyOf(biomes);
        Objects.requireNonNull(source, "source");
    }

    /**
     * Options for a normal /rtp: every rule applies.
     *
     * @param world  the target world
     * @param biomes biomes to land in, or empty
     * @return the options
     */
    public static @NotNull RtpOptions standard(@NotNull World world, @NotNull Set<NamespacedKey> biomes) {
        return new RtpOptions(world, biomes, SearchSource.COMMAND, true, true, true);
    }

    /**
     * Options for an admin sending a player: no warmup, cooldown or cost.
     *
     * @param world the target world
     * @return the options
     */
    public static @NotNull RtpOptions admin(@NotNull World world) {
        return new RtpOptions(world, Set.of(), SearchSource.ADMIN, false, false, false);
    }
}
