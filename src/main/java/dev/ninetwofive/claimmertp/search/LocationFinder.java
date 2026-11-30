package dev.ninetwofive.claimmertp.search;

import dev.ninetwofive.claimmertp.claim.ChunkPos;
import dev.ninetwofive.claimmertp.claim.ClaimBufferEvaluator;
import dev.ninetwofive.claimmertp.claim.ClaimProvider;
import dev.ninetwofive.claimmertp.safety.RejectionReason;
import dev.ninetwofive.claimmertp.safety.SafetyValidator;
import dev.ninetwofive.claimmertp.safety.SafetyVerdict;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.search.SearchResult.RefusalReason;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.settings.SearchSettings;
import dev.ninetwofive.claimmertp.settings.WorldSettings;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds safe, claim-free landing spots without ever blocking a server thread.
 *
 * <h2>How a search runs</h2>
 * <ol>
 *   <li>World facts (spawn, border) are captured once on the global thread.</li>
 *   <li>On an async thread, a batch of {@code attempts-per-batch} columns is drawn. Each is first checked
 *       against claims (an in-memory lookup), and optionally nudged to the claim frontier.</li>
 *   <li>Survivors have their chunk loaded with {@code World#getChunkAtAsync}; the column is then checked by
 *       the {@link SafetyValidator} on the thread that owns that chunk's region.</li>
 *   <li>If the batch found nothing, the next batch is scheduled after an exponential backoff
 *       ({@code initial-backoff-ticks × backoff-multiplier^n}, capped at {@code max-backoff-ticks}).</li>
 *   <li>The search ends at the first safe spot, after {@code max-attempts} candidates, after
 *       {@link #SEARCH_TIMEOUT}, or when cancelled.</li>
 * </ol>
 *
 * <p>Region threads only ever run the per-column check, which reads a few dozen blocks. Everything else,
 * including claim lookups and backoff waits, happens on async threads, so a heavily claimed world costs
 * search time, never tick time.</p>
 *
 * <p>Concurrency across requests is limited by {@link SearchQueue}, not here.</p>
 */
public final class LocationFinder implements LocationSearch {

    /** Longest a single search may run before it gives up. */
    public static final Duration SEARCH_TIMEOUT = Duration.ofSeconds(60);

    /** Longest a single chunk load and check may take before the candidate is dropped. */
    static final Duration CANDIDATE_TIMEOUT = Duration.ofSeconds(20);

    private final Server server;
    private final TaskScheduler scheduler;
    private final Supplier<RtpSettings> settings;
    private final ClaimProvider claims;
    private final Logger logger;
    private final Set<Search> active = ConcurrentHashMap.newKeySet();
    private volatile boolean shutdown;

    /**
     * Creates a finder.
     *
     * @param server    the server, used to resolve worlds
     * @param scheduler the plugin scheduler
     * @param settings  supplies the current settings snapshot; read once per search
     * @param claims    the claim source
     * @param logger    for debug output and unexpected errors
     */
    public LocationFinder(@NotNull Server server, @NotNull TaskScheduler scheduler,
                          @NotNull Supplier<RtpSettings> settings, @NotNull ClaimProvider claims,
                          @NotNull Logger logger) {
        this.server = Objects.requireNonNull(server, "server");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.claims = Objects.requireNonNull(claims, "claims");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public @NotNull CompletableFuture<SearchResult> search(@NotNull SearchRequest request) {
        Objects.requireNonNull(request, "request");
        if (shutdown) {
            return refused(RefusalReason.SHUTTING_DOWN);
        }
        RtpSettings snapshot = settings.get();
        World world = server.getWorld(request.worldId());
        if (world == null) {
            return refused(RefusalReason.WORLD_NOT_FOUND);
        }
        Optional<WorldSettings> worldSettings = snapshot.enabledWorld(world.getName());
        if (worldSettings.isEmpty()) {
            return refused(RefusalReason.WORLD_DISABLED);
        }
        WorldSettings ws = worldSettings.get();
        long start = System.nanoTime();
        CompletableFuture<SearchResult> result = new CompletableFuture<>();
        scheduler.supplyGlobal(() -> capture(world, ws))
                .whenComplete((context, error) -> {
                    if (error != null) {
                        logger.log(Level.WARNING, "Could not read world " + world.getName() + " for RTP", error);
                        result.complete(new SearchResult.NotFound(0, Map.of(RejectionReason.ERROR, 1), elapsed(start)));
                        return;
                    }
                    Search search = new Search(request, snapshot, ws, world, context, result, start);
                    active.add(search);
                    result.whenComplete((ignored, ignoredError) -> active.remove(search));
                    if (shutdown) {
                        result.complete(new SearchResult.Refused(RefusalReason.SHUTTING_DOWN));
                        return;
                    }
                    scheduler.runAsync(search::runBatch);
                });
        return result;
    }

    /**
     * Re-checks a previously found location, for example one taken from the cache, against the current
     * terrain and claims. Loads the chunk asynchronously if needed; never generates it.
     *
     * @param location the feet location to check
     * @param playerId the player who will use it, or {@code null}
     * @return the refreshed safe spot, or empty if it is no longer usable
     */
    public @NotNull CompletableFuture<Optional<SafetyVerdict.Safe>> revalidate(@NotNull Location location,
                                                                                @Nullable UUID playerId) {
        World world = location.getWorld();
        if (world == null || shutdown) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        RtpSettings snapshot = settings.get();
        Optional<WorldSettings> ws = snapshot.enabledWorld(world.getName());
        if (ws.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        BlockColumn column = new BlockColumn(location.getBlockX(), location.getBlockZ());
        ClaimBufferEvaluator evaluator = new ClaimBufferEvaluator(claims, snapshot.claims());
        if (!evaluator.isClear(world.getUID(), column.chunk(), playerId)) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        SafetyValidator validator = new SafetyValidator(snapshot.safety());
        return checkColumn(world, ws.get(), validator, column, Set.of(), false)
                .thenApply(verdict -> verdict instanceof SafetyVerdict.Safe safe
                        ? Optional.of(safe) : Optional.<SafetyVerdict.Safe>empty());
    }

    /**
     * Stops accepting searches and ends every running one with {@link RefusalReason#SHUTTING_DOWN}.
     */
    public void shutdown() {
        shutdown = true;
        for (Search search : List.copyOf(active)) {
            search.result.complete(new SearchResult.Refused(RefusalReason.SHUTTING_DOWN));
        }
        active.clear();
    }

    /**
     * Returns the number of searches currently running.
     *
     * @return the active search count
     */
    public int activeSearches() {
        return active.size();
    }

    // ------------------------------------------------------------------ internals

    private @NotNull WorldContext capture(@NotNull World world, @NotNull WorldSettings ws) {
        int centerX = ws.centerX();
        int centerZ = ws.centerZ();
        if (ws.useWorldSpawn()) {
            Location spawn = world.getSpawnLocation();
            centerX = spawn.getBlockX();
            centerZ = spawn.getBlockZ();
        }
        WorldBorder border = world.getWorldBorder();
        Location borderCenter = border.getCenter();
        return new WorldContext(world.getUID(), world.getName(), centerX, centerZ,
                borderCenter.getX(), borderCenter.getZ(), border.getSize() / 2.0);
    }

    private @NotNull CompletableFuture<SafetyVerdict> checkColumn(@NotNull World world, @NotNull WorldSettings ws,
                                                                  @NotNull SafetyValidator validator,
                                                                  @NotNull BlockColumn column,
                                                                  @NotNull Set<NamespacedKey> biomes,
                                                                  boolean generate) {
        ChunkPos chunk = column.chunk();
        CompletableFuture<SafetyVerdict> verdict;
        try {
            verdict = world.getChunkAtAsync(chunk.x(), chunk.z(), generate)
                    .thenCompose(loaded -> {
                        if (loaded == null) {
                            return CompletableFuture.completedFuture(SafetyVerdict.reject(RejectionReason.NOT_GENERATED));
                        }
                        return scheduler.supplyAtChunk(world, chunk.x(), chunk.z(), () -> {
                            // The load ticket is gone once the future completes; never force a sync load.
                            if (!world.isChunkLoaded(chunk.x(), chunk.z())) {
                                return SafetyVerdict.reject(RejectionReason.ERROR);
                            }
                            return validator.evaluate(world, ws, column.x(), column.z(), biomes);
                        });
                    });
        } catch (RuntimeException error) {
            verdict = CompletableFuture.failedFuture(error);
        }
        return verdict
                .orTimeout(CANDIDATE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                .exceptionally(error -> {
                    if (server.getWorld(world.getUID()) == null) {
                        return SafetyVerdict.reject(RejectionReason.WORLD_UNLOADED);
                    }
                    if (settings.get().debug()) {
                        logger.log(Level.INFO, "RTP candidate " + column + " in " + world.getName() + " failed", error);
                    }
                    return SafetyVerdict.reject(RejectionReason.ERROR);
                });
    }

    private static @NotNull CompletableFuture<SearchResult> refused(@NotNull RefusalReason reason) {
        return CompletableFuture.completedFuture(new SearchResult.Refused(reason));
    }

    private static long elapsed(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    /** One running request. Batches run one after another, so state is only touched by one thread at a time. */
    private final class Search {

        private final SearchRequest request;
        private final RtpSettings snapshot;
        private final SearchSettings pacing;
        private final WorldSettings ws;
        private final World world;
        private final CandidateGenerator generator;
        private final ClaimBufferEvaluator claimCheck;
        private final SafetyValidator validator;
        private final CompletableFuture<SearchResult> result;
        private final long startNanos;
        private final int maxAttempts;
        private final EnumMap<RejectionReason, Integer> rejections = new EnumMap<>(RejectionReason.class);
        private int attempts;
        private int emptyBatches;

        private Search(@NotNull SearchRequest request, @NotNull RtpSettings snapshot, @NotNull WorldSettings ws,
                       @NotNull World world, @NotNull WorldContext context,
                       @NotNull CompletableFuture<SearchResult> result, long startNanos) {
            this.request = request;
            this.snapshot = snapshot;
            this.pacing = snapshot.search();
            this.ws = ws;
            this.world = world;
            this.generator = new CandidateGenerator(ws, context, snapshot.safety().hazardRadius());
            this.claimCheck = new ClaimBufferEvaluator(claims, snapshot.claims());
            this.validator = new SafetyValidator(snapshot.safety());
            this.result = result;
            this.startNanos = startNanos;
            int configured = request.targetBiomes().isEmpty() ? pacing.maxAttempts() : pacing.biomeMaxAttempts();
            this.maxAttempts = Math.max(1, request.maxAttempts().orElse(configured));
        }

        /** Runs on an async thread: draws, claim-checks and dispatches one batch. */
        void runBatch() {
            if (result.isDone()) {
                return;
            }
            if (shutdown) {
                result.complete(new SearchResult.Refused(RefusalReason.SHUTTING_DOWN));
                return;
            }
            if (System.nanoTime() - startNanos > SEARCH_TIMEOUT.toNanos()) {
                finishNotFound();
                return;
            }
            int size = Math.min(pacing.attemptsPerBatch(), maxAttempts - attempts);
            attempts += size;
            List<CompletableFuture<SafetyVerdict>> batch = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                batch.add(tryCandidate());
            }
            CompletableFuture.allOf(batch.toArray(CompletableFuture[]::new))
                    .whenComplete((ignored, error) -> afterBatch(batch));
        }

        private @NotNull CompletableFuture<SafetyVerdict> tryCandidate() {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            BlockColumn column = generator.next(random);
            if (column == null) {
                return completed(RejectionReason.OUTSIDE_AREA);
            }
            UUID worldId = world.getUID();
            if (!claimCheck.isClear(worldId, column.chunk(), request.playerId())) {
                if (!claimCheck.shouldNudge(random)) {
                    return completed(RejectionReason.CLAIMED);
                }
                ChunkPos frontier = claimCheck.nudge(worldId, column.chunk(), request.playerId(), random);
                if (frontier == null) {
                    return completed(RejectionReason.CLAIMED);
                }
                column = generator.withEdgeMargin(column.moveTo(frontier));
                if (!generator.accepts(column)) {
                    return completed(RejectionReason.OUTSIDE_AREA);
                }
            }
            return checkColumn(world, ws, validator, column, request.targetBiomes(), !pacing.generatedChunksOnly());
        }

        /** Runs on whichever thread finished the batch's last candidate; only tallies and reschedules. */
        private void afterBatch(@NotNull List<CompletableFuture<SafetyVerdict>> batch) {
            if (result.isDone()) {
                return;
            }
            for (CompletableFuture<SafetyVerdict> future : batch) {
                SafetyVerdict verdict = future.getNow(SafetyVerdict.reject(RejectionReason.ERROR));
                if (verdict instanceof SafetyVerdict.Safe safe) {
                    finishFound(safe);
                    return;
                }
                if (verdict instanceof SafetyVerdict.Unsafe unsafe) {
                    rejections.merge(unsafe.reason(), 1, Integer::sum);
                }
            }
            if (attempts >= maxAttempts) {
                finishNotFound();
                return;
            }
            long ticks = pacing.backoffTicks(emptyBatches++);
            scheduler.runAsyncLater(this::runBatch, Duration.ofMillis(ticks * 50L));
        }

        private void finishFound(@NotNull SafetyVerdict.Safe safe) {
            SearchResult.Found found = new SearchResult.Found(safe.location(), safe.biome(), attempts,
                    elapsed(startNanos), false);
            if (result.complete(found) && snapshot.debug()) {
                logger.info("RTP " + request.source() + " in " + world.getName() + ": found "
                        + format(safe.location()) + " after " + attempts + " candidates in " + found.elapsedMillis()
                        + " ms; rejected " + rejections);
            }
        }

        private void finishNotFound() {
            SearchResult.NotFound notFound = new SearchResult.NotFound(attempts, rejections, elapsed(startNanos));
            if (result.complete(notFound) && snapshot.debug()) {
                logger.info("RTP " + request.source() + " in " + world.getName() + ": nothing after " + attempts
                        + " candidates in " + notFound.elapsedMillis() + " ms; rejected " + rejections);
            }
        }

        private static @NotNull CompletableFuture<SafetyVerdict> completed(@NotNull RejectionReason reason) {
            return CompletableFuture.completedFuture(SafetyVerdict.reject(reason));
        }

        private static @NotNull String format(@NotNull Location location) {
            return location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ();
        }
    }
}
