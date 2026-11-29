package dev.ninetwofive.claimmertp.settings;

/**
 * The {@code search} section: how much work a single request may do and how it is paced.
 *
 * @param attemptsPerBatch     candidates checked in parallel before yielding, at least 1
 * @param maxAttempts          candidates per request before giving up, at least 1
 * @param biomeMaxAttempts     candidates per biome-targeted request, at least 1
 * @param initialBackoffTicks  delay before the second batch, at least 1
 * @param backoffMultiplier    growth of the delay after each empty batch, at least 1.0
 * @param maxBackoffTicks      cap on the delay, at least {@code initialBackoffTicks}
 * @param maxConcurrent        searches running at once server-wide, at least 1
 * @param maxQueueSize         queued requests before new ones are refused, at least 0
 * @param generatedChunksOnly  whether to skip chunks that have never been generated
 * @param cacheEnabled         whether to keep pre-computed spots per world
 * @param cacheSizePerWorld    spots kept ready per world, at least 1
 * @param cacheRefillSeconds   seconds between refill passes, at least 1
 */
public record SearchSettings(int attemptsPerBatch, int maxAttempts, int biomeMaxAttempts,
                             long initialBackoffTicks, double backoffMultiplier, long maxBackoffTicks,
                             int maxConcurrent, int maxQueueSize, boolean generatedChunksOnly,
                             boolean cacheEnabled, int cacheSizePerWorld, int cacheRefillSeconds) {

    /**
     * Returns the backoff before the batch with the given index (0 = first retry), in ticks.
     *
     * @param retry how many empty batches have run so far, starting at 0
     * @return the delay in ticks, between {@link #initialBackoffTicks()} and {@link #maxBackoffTicks()}
     */
    public long backoffTicks(int retry) {
        double delay = initialBackoffTicks * Math.pow(backoffMultiplier, Math.max(0, retry));
        if (Double.isNaN(delay) || delay >= maxBackoffTicks) {
            return maxBackoffTicks;
        }
        return Math.max(initialBackoffTicks, Math.round(delay));
    }
}
