package dev.ninetwofive.claimmertp.claim;

import dev.ninetwofive.claimmertp.settings.ClaimSettings;
import java.util.Collection;
import java.util.Objects;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides whether a chunk is far enough from claims, and moves claim-blocked candidates toward the
 * unclaimed frontier when frontier nudging is on.
 *
 * <p>Stateless apart from its inputs and safe from any thread. Every query is bounded: a clear check
 * is one provider call, and a nudge makes at most {@link #MAX_NUDGE_STEPS} + 2 of them.</p>
 */
public final class ClaimBufferEvaluator {

    /** Furthest a nudge walks outward, in chunks, before giving up. */
    public static final int MAX_NUDGE_STEPS = 64;

    private final ClaimProvider provider;
    private final ClaimSettings settings;

    /**
     * Creates an evaluator.
     *
     * @param provider the claim source
     * @param settings the {@code claimme} settings
     */
    public ClaimBufferEvaluator(@NotNull ClaimProvider provider, @NotNull ClaimSettings settings) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns whether claims are checked at all.
     *
     * @return {@code false} when disabled in config or ClaimMe is absent
     */
    public boolean isActive() {
        return settings.enabled() && provider.isActive();
    }

    /**
     * Returns whether a chunk and the buffer around it are free of other players' claims.
     *
     * @param worldId  the world's UUID
     * @param chunk    the candidate chunk
     * @param playerId the requesting player, or {@code null} for background searches (counts every claim)
     * @return {@code true} if the player may land in this chunk
     */
    public boolean isClear(@NotNull UUID worldId, @NotNull ChunkPos chunk, @Nullable UUID playerId) {
        if (!isActive()) {
            return true;
        }
        return !provider.hasClaimWithin(worldId, chunk.x(), chunk.z(), buffer(), ignoredOwner(playerId));
    }

    /**
     * Decides whether a claim-blocked candidate should be nudged this time, using the configured weight.
     *
     * @param random the random source
     * @return {@code true} if {@link #nudge} should be tried
     */
    public boolean shouldNudge(@NotNull RandomGenerator random) {
        return isActive() && settings.nudgeEnabled() && settings.nudgeWeightPercent() > 0
                && random.nextInt(100) < settings.nudgeWeightPercent();
    }

    /**
     * Moves a claim-blocked chunk outward, away from the claims around it, to the first chunk whose
     * buffer is clear, then {@code distance-chunks} further if that is also clear.
     *
     * <p>The direction is from the centre of the nearby claimed chunks through the candidate, so players
     * land just past the edge of settled land rather than deeper inside it. When the candidate sits
     * exactly on that centre a random direction is used.</p>
     *
     * @param worldId  the world's UUID
     * @param blocked  the claim-blocked chunk
     * @param playerId the requesting player, or {@code null}
     * @param random   random source for the tie-break direction
     * @return a clear chunk, or {@code null} if none was found within {@link #MAX_NUDGE_STEPS}
     */
    public @Nullable ChunkPos nudge(@NotNull UUID worldId, @NotNull ChunkPos blocked, @Nullable UUID playerId,
                                    @NotNull RandomGenerator random) {
        if (!isActive()) {
            return blocked;
        }
        UUID ignore = ignoredOwner(playerId);
        int scanRadius = Math.min(provider.maxQueryRadius(), buffer() + 1);
        Collection<ChunkPos> nearby = provider.claimedChunksNear(worldId, blocked.x(), blocked.z(), scanRadius, ignore);

        double dirX;
        double dirZ;
        if (nearby.isEmpty()) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            dirX = Math.cos(angle);
            dirZ = Math.sin(angle);
        } else {
            double sumX = 0;
            double sumZ = 0;
            for (ChunkPos chunk : nearby) {
                sumX += chunk.x();
                sumZ += chunk.z();
            }
            dirX = blocked.x() - sumX / nearby.size();
            dirZ = blocked.z() - sumZ / nearby.size();
            double length = Math.hypot(dirX, dirZ);
            if (length < 1.0e-6) {
                double angle = random.nextDouble() * Math.PI * 2.0;
                dirX = Math.cos(angle);
                dirZ = Math.sin(angle);
            } else {
                dirX /= length;
                dirZ /= length;
            }
        }

        for (int step = 1; step <= MAX_NUDGE_STEPS; step++) {
            ChunkPos next = offset(blocked, dirX, dirZ, step);
            if (next.equals(blocked)) {
                continue;
            }
            if (!provider.hasClaimWithin(worldId, next.x(), next.z(), buffer(), ignore)) {
                int extra = settings.nudgeDistanceChunks();
                if (extra == 0) {
                    return next;
                }
                ChunkPos further = offset(blocked, dirX, dirZ, step + extra);
                return provider.hasClaimWithin(worldId, further.x(), further.z(), buffer(), ignore) ? next : further;
            }
        }
        return null;
    }

    private int buffer() {
        return Math.min(settings.bufferChunks(), provider.maxQueryRadius());
    }

    private @Nullable UUID ignoredOwner(@Nullable UUID playerId) {
        return settings.avoidOwnClaims() ? null : playerId;
    }

    private static @NotNull ChunkPos offset(@NotNull ChunkPos origin, double dirX, double dirZ, int distance) {
        return new ChunkPos(origin.x() + (int) Math.round(dirX * distance),
                origin.z() + (int) Math.round(dirZ * distance));
    }
}
