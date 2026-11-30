package dev.ninetwofive.claimmertp.search;

import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNull;

/**
 * Something that can run a {@link SearchRequest}.
 */
@FunctionalInterface
public interface LocationSearch {

    /**
     * Starts a search. The returned future always completes normally; failures are reported as
     * {@link SearchResult.NotFound} or {@link SearchResult.Refused}. Cancelling the future stops the
     * search at its next batch.
     *
     * @param request the request
     * @return the result
     */
    @NotNull CompletableFuture<SearchResult> search(@NotNull SearchRequest request);
}
