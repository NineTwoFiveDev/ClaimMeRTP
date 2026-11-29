package dev.ninetwofive.claimmertp.search;

import dev.ninetwofive.claimmertp.claim.ChunkPos;
import dev.ninetwofive.claimmertp.claim.ClaimBufferEvaluator;
import dev.ninetwofive.claimmertp.claim.ClaimProvider;
import dev.ninetwofive.claimmertp.scheduler.ScheduledTask;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.settings.SearchSettings;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps a few safe spots ready per world so most /rtp requests skip the search entirely.
 *
 * <p>A background timer tops each enabled world up to {@code size-per-world}, running at most one refill
 * search per world at a time through the shared {@link SearchQueue}, so refills compete fairly with
 * players. Refill searches count every claim (no owner exemption), so a cached spot is valid for anyone.</p>
 *
 * <p>Spots expire after {@link #MAX_AGE}. Before a spot is handed out it is re-checked against claims if
 * claims changed since it was found; the caller must still re-check terrain with
 * {@link LocationFinder#revalidate}, which {@link RtpSearchService} does.</p>
 */
public final class LocationCache {

    /** Oldest a cached spot may be before it is discarded. */
    public static final Duration MAX_AGE = Duration.ofMinutes(10);

    private final Server server;
    private final TaskScheduler scheduler;
    private final Supplier<RtpSettings> settings;
    private final ClaimProvider claims;
    private final LocationSearch refillSearch;
    private final Map<UUID, ConcurrentLinkedDeque<Spot>> spots = new ConcurrentHashMap<>();
    private final Set<UUID> refilling = ConcurrentHashMap.newKeySet();
    private volatile @Nullable ScheduledTask timer;

    /**
     * A cached location.
     *
     * @param location     feet position
     * @param biome        biome at the feet
     * @param claimVersion claim data version when it was found
     * @param foundAtNanos {@link System#nanoTime()} when it was found
     */
    public record Spot(@NotNull Location location, @NotNull NamespacedKey biome, long claimVersion, long foundAtNanos) {

        /**
         * Copies the location.
         */
        public Spot {
            location = Objects.requireNonNull(location, "location").clone();
            Objects.requireNonNull(biome, "biome");
        }

        @Override
        public @NotNull Location location() {
            return location.clone();
        }
    }

    /**
     * Creates a cache. Call {@link #start()} to begin refilling.
     *
     * @param server       the server, used to resolve worlds
     * @param scheduler    the plugin scheduler
     * @param settings     supplies the current settings
     * @param claims       the claim source
     * @param refillSearch runs refill searches; normally the shared {@link SearchQueue}
     */
    public LocationCache(@NotNull Server server, @NotNull TaskScheduler scheduler,
                         @NotNull Supplier<RtpSettings> settings, @NotNull ClaimProvider claims,
                         @NotNull LocationSearch refillSearch) {
        this.server = Objects.requireNonNull(server, "server");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.claims = Objects.requireNonNull(claims, "claims");
        this.refillSearch = Objects.requireNonNull(refillSearch, "refillSearch");
    }

    /**
     * Starts (or restarts, after a reload) the refill timer using the current settings. Does nothing if
     * the cache is disabled.
     */
    public synchronized void start() {
        stop();
        SearchSettings search = settings.get().search();
        if (!search.cacheEnabled()) {
            spots.clear();
            return;
        }
        Duration period = Duration.ofSeconds(search.cacheRefillSeconds());
        timer = scheduler.runAsyncTimer(this::refill, Duration.ofSeconds(5), period);
    }

    /**
     * Stops the refill timer. Cached spots are kept.
     */
    public synchronized void stop() {
        ScheduledTask current = timer;
        if (current != null) {
            current.cancel();
        }
        timer = null;
    }

    /**
     * Drops every cached spot, for example after a reload changed the rules.
     */
    public void clear() {
        spots.clear();
    }

    /**
     * Takes the oldest usable spot for a world, discarding expired spots and spots now too close to a
     * claim. Cheap and safe from any thread; does not touch terrain.
     *
     * @param worldId  the world
     * @param playerId the player who will use it, or {@code null}
     * @return a spot, or empty if none is ready
     */
    public @NotNull Optional<Spot> take(@NotNull UUID worldId, @Nullable UUID playerId) {
        RtpSettings snapshot = settings.get();
        if (!snapshot.search().cacheEnabled()) {
            return Optional.empty();
        }
        ConcurrentLinkedDeque<Spot> deque = spots.get(worldId);
        if (deque == null) {
            return Optional.empty();
        }
        ClaimBufferEvaluator evaluator = new ClaimBufferEvaluator(claims, snapshot.claims());
        long version = claims.dataVersion();
        long now = System.nanoTime();
        Spot spot;
        while ((spot = deque.pollFirst()) != null) {
            if (now - spot.foundAtNanos() > MAX_AGE.toNanos()) {
                continue;
            }
            Location location = spot.location();
            if (spot.claimVersion() != version && !evaluator.isClear(worldId,
                    ChunkPos.ofBlock(location.getBlockX(), location.getBlockZ()),
                    playerId)) {
                continue;
            }
            return Optional.of(spot);
        }
        return Optional.empty();
    }

    /**
     * Returns how many spots are ready for a world.
     *
     * @param worldId the world
     * @return the number of cached spots
     */
    public int size(@NotNull UUID worldId) {
        ConcurrentLinkedDeque<Spot> deque = spots.get(worldId);
        return deque == null ? 0 : deque.size();
    }

    /** Runs on an async thread: starts one refill search for every world below its target size. */
    private void refill() {
        RtpSettings snapshot = settings.get();
        SearchSettings search = snapshot.search();
        if (!search.cacheEnabled()) {
            return;
        }
        spots.keySet().removeIf(id -> server.getWorld(id) == null);
        for (WorldSettings ws : snapshot.worlds().values()) {
            if (!ws.enabled()) {
                continue;
            }
            World world = server.getWorld(ws.name());
            if (world == null) {
                continue;
            }
            UUID worldId = world.getUID();
            if (size(worldId) >= search.cacheSizePerWorld() || !refilling.add(worldId)) {
                continue;
            }
            long version = claims.dataVersion();
            SearchRequest request = new SearchRequest(worldId, null, Set.of(), SearchSource.CACHE_REFILL,
                    OptionalInt.empty());
            refillSearch.search(request).whenComplete((result, error) -> {
                try {
                    if (result instanceof SearchResult.Found found
                            && size(worldId) < settings.get().search().cacheSizePerWorld()) {
                        spots.computeIfAbsent(worldId, id -> new ConcurrentLinkedDeque<>())
                                .addLast(new Spot(found.location(), found.biome(), version, System.nanoTime()));
                    }
                } finally {
                    refilling.remove(worldId);
                }
            });
        }
    }
}
