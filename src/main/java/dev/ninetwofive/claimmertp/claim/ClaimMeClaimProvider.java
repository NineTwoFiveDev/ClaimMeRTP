package dev.ninetwofive.claimmertp.claim;

import dev.ninetwofive.claimme.api.ChunkCoord;
import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.api.ClaimMeApi;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link ClaimProvider} backed by ClaimMe's public {@link ClaimMeApi}.
 *
 * <p>This is the only class that references ClaimMe types. It must only be loaded after
 * {@link ClaimProviders} has confirmed ClaimMe is enabled, otherwise the JVM fails to link it.</p>
 */
final class ClaimMeClaimProvider implements ClaimProvider {

    /** Oldest ClaimMe API version this provider works with. */
    static final int REQUIRED_API_VERSION = 1;

    private final ClaimMeApi api;

    ClaimMeClaimProvider(@NotNull ClaimMeApi api) {
        this.api = Objects.requireNonNull(api, "api");
    }

    /**
     * Looks up the running ClaimMe API.
     *
     * @return the provider, or {@code null} if ClaimMe has not registered a compatible API
     */
    static @Nullable ClaimMeClaimProvider lookup() {
        ClaimMeApi api = ClaimMeApi.get();
        if (api == null || api.apiVersion() < REQUIRED_API_VERSION) {
            return null;
        }
        return new ClaimMeClaimProvider(api);
    }

    @Override
    public @NotNull String name() {
        return "ClaimMe";
    }

    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    public boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                  @Nullable UUID ignoreOwner) {
        return api.hasClaimWithin(worldId, chunkX, chunkZ, radius, ignoreOwner);
    }

    @Override
    public @NotNull Collection<ChunkPos> claimedChunksNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                                           @Nullable UUID ignoreOwner) {
        Set<ClaimInfo> claims = api.claimsNear(worldId, chunkX, chunkZ, radius);
        if (claims.isEmpty()) {
            return List.of();
        }
        int r = Math.clamp(radius, 0, api.maxQueryRadius());
        List<ChunkPos> out = new ArrayList<>();
        for (ClaimInfo claim : claims) {
            if (ignoreOwner != null && claim.ownerId().equals(ignoreOwner)) {
                continue;
            }
            for (ChunkCoord coord : claim.chunks()) {
                if (Math.abs(coord.x() - chunkX) <= r && Math.abs(coord.z() - chunkZ) <= r) {
                    out.add(new ChunkPos(coord.x(), coord.z()));
                }
            }
        }
        return out;
    }

    @Override
    public int maxQueryRadius() {
        return api.maxQueryRadius();
    }

    @Override
    public long dataVersion() {
        return api.dataVersion();
    }
}
