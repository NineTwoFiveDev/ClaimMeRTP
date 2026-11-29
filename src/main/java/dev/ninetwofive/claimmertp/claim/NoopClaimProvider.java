package dev.ninetwofive.claimmertp.claim;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Used when ClaimMe is not installed or claim avoidance is disabled: every chunk is clear.
 */
public final class NoopClaimProvider implements ClaimProvider {

    /** The shared instance. */
    public static final NoopClaimProvider INSTANCE = new NoopClaimProvider();

    private NoopClaimProvider() {
    }

    @Override
    public @NotNull String name() {
        return "none";
    }

    @Override
    public boolean isActive() {
        return false;
    }

    @Override
    public boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                  @Nullable UUID ignoreOwner) {
        return false;
    }

    @Override
    public @NotNull Collection<ChunkPos> claimedChunksNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                                           @Nullable UUID ignoreOwner) {
        return List.of();
    }

    @Override
    public int maxQueryRadius() {
        return Integer.MAX_VALUE;
    }

    @Override
    public long dataVersion() {
        return 0L;
    }
}
