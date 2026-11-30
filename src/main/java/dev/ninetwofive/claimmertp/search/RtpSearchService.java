package dev.ninetwofive.claimmertp.search;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;

/**
 * The entry point other modules use to find a location: cache first, then the queued search.
 *
 * <p>A cached spot is re-checked against current terrain before it is returned. If it is no longer safe
 * the request falls through to a normal search, so callers always get a fresh, valid result.</p>
 */
public final class RtpSearchService {

    private final LocationFinder finder;
    private final SearchQueue queue;
    private final LocationCache cache;

    /**
     * Creates the service.
     *
     * @param finder the finder (for revalidating cached spots)
     * @param queue  the shared queue in front of the finder
     * @param cache  the location cache
     */
    public RtpSearchService(@NotNull LocationFinder finder, @NotNull SearchQueue queue, @NotNull LocationCache cache) {
        this.finder = Objects.requireNonNull(finder, "finder");
        this.queue = Objects.requireNonNull(queue, "queue");
        this.cache = Objects.requireNonNull(cache, "cache");
    }

    /**
     * Finds a location for a request.
     *
     * @param request the request
     * @return a ticket; {@code queuePosition} is 0 when served from the cache or started immediately
     */
    public @NotNull SearchQueue.Ticket submit(@NotNull SearchRequest request) {
        Objects.requireNonNull(request, "request");
        if (!request.canUseCache()) {
            return queue.submit(request);
        }
        UUID player = request.playerId();
        if (player != null && queue.isSearching(player)) {
            return queue.submit(request);
        }
        Optional<LocationCache.Spot> spot = cache.take(request.worldId(), player);
        if (spot.isEmpty()) {
            return queue.submit(request);
        }
        long start = System.nanoTime();
        CompletableFuture<SearchResult> result = finder.revalidate(spot.get().location(), player)
                .thenCompose(safe -> {
                    if (safe.isPresent()) {
                        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                        return CompletableFuture.<SearchResult>completedFuture(new SearchResult.Found(
                                safe.get().location(), safe.get().biome(), 1, elapsed, true));
                    }
                    return queue.submit(request).result();
                });
        return new SearchQueue.Ticket(result, 0);
    }

    /**
     * Cancels a player's pending search.
     *
     * @param playerId the player
     * @return {@code true} if one was cancelled
     */
    public boolean cancel(@NotNull UUID playerId) {
        return queue.cancel(playerId);
    }

    /**
     * Returns whether a player has a search queued or running.
     *
     * @param playerId the player
     * @return {@code true} if so
     */
    public boolean isSearching(@NotNull UUID playerId) {
        return queue.isSearching(playerId);
    }

    /**
     * Returns the queue, for diagnostics.
     *
     * @return the queue
     */
    public @NotNull SearchQueue queue() {
        return queue;
    }

    /**
     * Returns the cache, for diagnostics and reloads.
     *
     * @return the cache
     */
    public @NotNull LocationCache cache() {
        return cache;
    }
}
