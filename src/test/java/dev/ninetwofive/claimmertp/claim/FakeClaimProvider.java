package dev.ninetwofive.claimmertp.claim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** In-memory claims for tests: chunk -> owner, one world. */
final class FakeClaimProvider implements ClaimProvider {

    final Map<ChunkPos, UUID> owners = new HashMap<>();
    int calls;
    long version;

    void claim(UUID owner, int x, int z) {
        owners.put(new ChunkPos(x, z), owner);
        version++;
    }

    @Override
    public @NotNull String name() {
        return "fake";
    }

    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    public boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius, @Nullable UUID ignoreOwner) {
        calls++;
        return !claimedChunksNear(worldId, chunkX, chunkZ, radius, ignoreOwner).isEmpty();
    }

    @Override
    public @NotNull Collection<ChunkPos> claimedChunksNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                                           @Nullable UUID ignoreOwner) {
        List<ChunkPos> out = new ArrayList<>();
        owners.forEach((pos, owner) -> {
            if (Math.abs(pos.x() - chunkX) <= radius && Math.abs(pos.z() - chunkZ) <= radius
                    && (ignoreOwner == null || !ignoreOwner.equals(owner))) {
                out.add(pos);
            }
        });
        return out;
    }

    @Override
    public int maxQueryRadius() {
        return 32;
    }

    @Override
    public long dataVersion() {
        return version;
    }
}
