package dev.ninetwofive.claimmertp.search;

import dev.ninetwofive.claimmertp.search.SearchResult.RefusalReason;
import dev.ninetwofive.claimmertp.settings.SearchSettings;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * Limits how many searches run at once and queues the rest, so a rush of /rtp after a restart cannot
 * flood the server with chunk loads.
 *
 * <ul>
 *   <li>At most {@code max-concurrent-searches} run at a time; later requests wait in FIFO order.</li>
 *   <li>At most {@code max-queue-size} wait; beyond that requests are refused with
 *       {@link RefusalReason#QUEUE_FULL}.</li>
 *   <li>Each player may have only one request queued or running
 *       ({@link RefusalReason#ALREADY_SEARCHING}). Background requests (no player) are not limited.</li>
 * </ul>
 *
 * <p>Thread-safe. State changes are guarded by this object's monitor and are O(1) apart from
 * {@link #cancel(UUID)}, which scans the queue.</p>
 */
public final class SearchQueue implements LocationSearch {

    private final LocationSearch delegate;
    private final Supplier<SearchSettings> settings;
    private final Deque<Entry> waiting = new ArrayDeque<>();
    private final Map<UUID, Entry> byPlayer = new HashMap<>();
    private int running;

    /**
     * Creates a queue.
     *
     * @param delegate the search that does the work
     * @param settings supplies the current limits; read on every submit
     */
    public SearchQueue(@NotNull LocationSearch delegate, @NotNull Supplier<SearchSettings> settings) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * A submitted request.
     *
     * @param result        completes with the search result
     * @param queuePosition 0 if it started immediately, otherwise its 1-based place in the queue,
     *                      or -1 if it was refused
     */
    public record Ticket(@NotNull CompletableFuture<SearchResult> result, int queuePosition) {
    }

    @Override
    public @NotNull CompletableFuture<SearchResult> search(@NotNull SearchRequest request) {
        return submit(request).result();
    }

    /**
     * Submits a request, starting it now if a slot is free.
     *
     * @param request the request
     * @return the ticket
     */
    public @NotNull Ticket submit(@NotNull SearchRequest request) {
        Objects.requireNonNull(request, "request");
        SearchSettings limits = settings.get();
        Entry entry;
        int position;
        synchronized (this) {
            UUID player = request.playerId();
            if (player != null && byPlayer.containsKey(player)) {
                return refused(RefusalReason.ALREADY_SEARCHING);
            }
            entry = new Entry(request);
            if (running < limits.maxConcurrent()) {
                running++;
                position = 0;
            } else if (waiting.size() < limits.maxQueueSize()) {
                waiting.addLast(entry);
                position = waiting.size();
            } else {
                return refused(RefusalReason.QUEUE_FULL);
            }
            if (player != null) {
                byPlayer.put(player, entry);
            }
        }
        if (position == 0) {
            start(entry);
        }
        return new Ticket(entry.result, position);
    }

    /**
     * Cancels a player's queued or running request. A running search stops at its next batch.
     *
     * @param playerId the player
     * @return {@code true} if the player had a request
     */
    public boolean cancel(@NotNull UUID playerId) {
        Entry entry;
        synchronized (this) {
            entry = byPlayer.remove(playerId);
            if (entry == null) {
                return false;
            }
            waiting.remove(entry);
        }
        entry.result.complete(new SearchResult.Refused(RefusalReason.CANCELLED));
        CompletableFuture<SearchResult> inner = entry.inner;
        if (inner != null) {
            inner.cancel(false);
        }
        return true;
    }

    /**
     * Returns whether a player has a request queued or running.
     *
     * @param playerId the player
     * @return {@code true} if so
     */
    public synchronized boolean isSearching(@NotNull UUID playerId) {
        return byPlayer.containsKey(playerId);
    }

    /**
     * Returns the number of running searches.
     *
     * @return running count
     */
    public synchronized int runningCount() {
        return running;
    }

    /**
     * Returns the number of waiting requests.
     *
     * @return queue length
     */
    public synchronized int waitingCount() {
        return waiting.size();
    }

    /**
     * Refuses every waiting request with {@link RefusalReason#SHUTTING_DOWN}. Running ones finish through
     * their delegate.
     */
    public void clear() {
        Deque<Entry> drained;
        synchronized (this) {
            drained = new ArrayDeque<>(waiting);
            waiting.clear();
            for (Iterator<Map.Entry<UUID, Entry>> it = byPlayer.entrySet().iterator(); it.hasNext(); ) {
                if (drained.contains(it.next().getValue())) {
                    it.remove();
                }
            }
        }
        for (Entry entry : drained) {
            entry.result.complete(new SearchResult.Refused(RefusalReason.SHUTTING_DOWN));
        }
    }

    private void start(@NotNull Entry entry) {
        if (entry.result.isDone()) {
            finished(entry);
            return;
        }
        CompletableFuture<SearchResult> inner;
        try {
            inner = delegate.search(entry.request);
        } catch (RuntimeException error) {
            inner = CompletableFuture.failedFuture(error);
        }
        entry.inner = inner;
        inner.whenComplete((result, error) -> {
            if (error != null) {
                entry.result.complete(new SearchResult.Refused(RefusalReason.CANCELLED));
            } else {
                entry.result.complete(result);
            }
            finished(entry);
        });
    }

    private void finished(@NotNull Entry entry) {
        Entry next;
        synchronized (this) {
            UUID player = entry.request.playerId();
            if (player != null) {
                byPlayer.remove(player, entry);
            }
            next = waiting.pollFirst();
            if (next == null) {
                running--;
            }
        }
        if (next != null) {
            start(next);
        }
    }

    private static @NotNull Ticket refused(@NotNull RefusalReason reason) {
        return new Ticket(CompletableFuture.completedFuture(new SearchResult.Refused(reason)), -1);
    }

    /** A request with its outer future and, once started, the delegate's future. */
    private static final class Entry {

        private final SearchRequest request;
        private final CompletableFuture<SearchResult> result = new CompletableFuture<>();
        private volatile CompletableFuture<SearchResult> inner;

        private Entry(@NotNull SearchRequest request) {
            this.request = request;
        }
    }
}
