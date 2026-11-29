package dev.ninetwofive.claimmertp.search;

import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A request to find one safe location.
 *
 * @param worldId          the target world's UUID
 * @param playerId         the player who will be teleported, or {@code null} for background searches
 *                         (which then avoid every claim, including the player's own)
 * @param targetBiomes     biomes to land in, or empty for any allowed biome
 * @param source           what started the search
 * @param maxAttempts      overrides the configured attempt limit when present
 */
public record SearchRequest(@NotNull UUID worldId, @Nullable UUID playerId, @NotNull Set<NamespacedKey> targetBiomes,
                            @NotNull SearchSource source, @NotNull OptionalInt maxAttempts) {

    /**
     * Validates and copies components.
     */
    public SearchRequest {
        Objects.requireNonNull(worldId, "worldId");
        targetBiomes = Set.copyOf(targetBiomes);
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(maxAttempts, "maxAttempts");
    }

    /**
     * Creates a request for a player with no biome preference.
     *
     * @param worldId  the world
     * @param playerId the player
     * @param source   what started it
     * @return the request
     */
    public static @NotNull SearchRequest forPlayer(@NotNull UUID worldId, @NotNull UUID playerId,
                                                   @NotNull SearchSource source) {
        return new SearchRequest(worldId, playerId, Set.of(), source, OptionalInt.empty());
    }

    /**
     * Returns a copy targeting specific biomes.
     *
     * @param biomes the biomes
     * @return the new request
     */
    public @NotNull SearchRequest withBiomes(@NotNull Set<NamespacedKey> biomes) {
        return new SearchRequest(worldId, playerId, biomes, source, maxAttempts);
    }

    /**
     * Returns whether a cached location can satisfy this request.
     *
     * @return {@code true} when no biome was requested and this is not itself a cache refill
     */
    public boolean canUseCache() {
        return targetBiomes.isEmpty() && source != SearchSource.CACHE_REFILL;
    }
}
