package dev.ninetwofive.claimmertp.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmertp.search.SearchResult.RefusalReason;
import dev.ninetwofive.claimmertp.settings.SearchSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class SearchQueueTest {

    private static final UUID WORLD = UUID.randomUUID();
    private final List<CompletableFuture<SearchResult>> started = new ArrayList<>();
    private final List<SearchRequest> requests = new ArrayList<>();

    private SearchQueue queue(int concurrent, int queueSize) {
        SearchSettings settings = new SearchSettings(8, 120, 250, 1, 1.5, 20, concurrent, queueSize,
                false, false, 5, 30);
        return new SearchQueue(request -> {
            CompletableFuture<SearchResult> future = new CompletableFuture<>();
            started.add(future);
            requests.add(request);
            return future;
        }, () -> settings);
    }

    private static SearchRequest player(UUID id) {
        return SearchRequest.forPlayer(WORLD, id, SearchSource.COMMAND);
    }

    private static SearchResult notFound() {
        return new SearchResult.NotFound(1, Map.of(), 0);
    }

    @Test
    void runsUpToLimitThenQueuesInOrder() {
        SearchQueue queue = queue(2, 10);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        UUID d = UUID.randomUUID();
        assertEquals(0, queue.submit(player(a)).queuePosition());
        assertEquals(0, queue.submit(player(b)).queuePosition());
        assertEquals(1, queue.submit(player(c)).queuePosition());
        SearchQueue.Ticket last = queue.submit(player(d));
        assertEquals(2, last.queuePosition());
        assertEquals(2, started.size());
        assertEquals(2, queue.runningCount());
        assertEquals(2, queue.waitingCount());

        started.get(0).complete(notFound());
        assertEquals(3, started.size());
        assertEquals(c, requests.get(2).playerId(), "FIFO");
        started.get(1).complete(notFound());
        started.get(2).complete(notFound());
        started.get(3).complete(notFound());
        assertTrue(last.result().isDone());
        assertEquals(0, queue.runningCount());
        assertEquals(0, queue.waitingCount());
    }

    @Test
    void refusesDuplicatePlayerAndFullQueue() {
        SearchQueue queue = queue(1, 1);
        UUID a = UUID.randomUUID();
        queue.submit(player(a));
        SearchQueue.Ticket dup = queue.submit(player(a));
        assertEquals(-1, dup.queuePosition());
        assertEquals(new SearchResult.Refused(RefusalReason.ALREADY_SEARCHING), dup.result().join());

        queue.submit(player(UUID.randomUUID()));
        SearchQueue.Ticket full = queue.submit(player(UUID.randomUUID()));
        assertEquals(new SearchResult.Refused(RefusalReason.QUEUE_FULL), full.result().join());
    }

    @Test
    void backgroundRequestsAreNotDeduplicated() {
        SearchQueue queue = queue(5, 5);
        SearchRequest background = new SearchRequest(WORLD, null, Set.of(), SearchSource.CACHE_REFILL,
                OptionalInt.empty());
        queue.submit(background);
        queue.submit(background);
        assertEquals(2, started.size());
    }

    @Test
    void cancelQueuedAndRunning() {
        SearchQueue queue = queue(1, 5);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        SearchQueue.Ticket running = queue.submit(player(a));
        SearchQueue.Ticket waiting = queue.submit(player(b));

        assertTrue(queue.cancel(b));
        assertEquals(new SearchResult.Refused(RefusalReason.CANCELLED), waiting.result().join());
        assertFalse(queue.isSearching(b));
        assertEquals(0, queue.waitingCount());

        assertTrue(queue.cancel(a));
        assertEquals(new SearchResult.Refused(RefusalReason.CANCELLED), running.result().join());
        assertTrue(started.get(0).isCancelled(), "running search is told to stop");
        assertEquals(0, queue.runningCount());
        assertFalse(queue.cancel(a));

        // The slot is free again.
        assertEquals(0, queue.submit(player(a)).queuePosition());
    }

    @Test
    void playerCanSearchAgainAfterFinishing() {
        SearchQueue queue = queue(1, 1);
        UUID a = UUID.randomUUID();
        queue.submit(player(a));
        assertTrue(queue.isSearching(a));
        started.get(0).complete(notFound());
        assertFalse(queue.isSearching(a));
        assertInstanceOf(SearchResult.NotFound.class, queue.submit(player(a)).result().getNow(notFound()));
    }

    @Test
    void clearRefusesWaiting() {
        SearchQueue queue = queue(1, 5);
        queue.submit(player(UUID.randomUUID()));
        UUID b = UUID.randomUUID();
        SearchQueue.Ticket waiting = queue.submit(player(b));
        queue.clear();
        assertEquals(new SearchResult.Refused(RefusalReason.SHUTTING_DOWN), waiting.result().join());
        assertFalse(queue.isSearching(b));
    }
}
