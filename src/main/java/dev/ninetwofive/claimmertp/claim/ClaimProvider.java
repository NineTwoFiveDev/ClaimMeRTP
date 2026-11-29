package dev.ninetwofive.claimmertp.claim;

import java.util.Collection;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where the search engine learns about land claims. Decouples the engine from ClaimMe so it can run
 * without it and be tested without a server.
 *
 * <p>Implementations must be safe to call from any thread and must not block.</p>
 */
public interface ClaimProvider {

    /**
     * Returns a short name for logs, such as {@code ClaimMe}.
     *
     * @return the provider name
     */
    @NotNull String name();

    /**
     * Returns whether claims are actually being checked. {@code false} for the no-op provider.
     *
     * @return {@code true} if this provider reflects real claims
     */
    boolean isActive();

    /**
     * Returns whether any counted claim has a chunk within {@code radius} chunks (square) of a chunk.
     *
     * @param worldId     the world's UUID
     * @param chunkX      centre chunk X
     * @param chunkZ      centre chunk Z
     * @param radius      radius in chunks, 0..{@link #maxQueryRadius()}
     * @param ignoreOwner claims owned by this player are not counted; {@code null} counts all
     * @return {@code true} if a counted claim is in the area
     */
    boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius, @Nullable UUID ignoreOwner);

    /**
     * Returns the claimed chunks within {@code radius} chunks (square) of a chunk, excluding claims
     * owned by {@code ignoreOwner}.
     *
     * @param worldId     the world's UUID
     * @param chunkX      centre chunk X
     * @param chunkZ      centre chunk Z
     * @param radius      radius in chunks, 0..{@link #maxQueryRadius()}
     * @param ignoreOwner claims owned by this player are left out; {@code null} includes all
     * @return the claimed chunks in the area, in no particular order
     */
    @NotNull Collection<ChunkPos> claimedChunksNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                                    @Nullable UUID ignoreOwner);

    /**
     * Returns the largest radius the provider can answer in one call.
     *
     * @return the maximum radius in chunks
     */
    int maxQueryRadius();

    /**
     * Returns a number that changes whenever claims change, used to invalidate cached spots.
     *
     * @return the data version
     */
    long dataVersion();
}
