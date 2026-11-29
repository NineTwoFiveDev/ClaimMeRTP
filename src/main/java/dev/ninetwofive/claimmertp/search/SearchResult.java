package dev.ninetwofive.claimmertp.search;

import dev.ninetwofive.claimmertp.safety.RejectionReason;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * The outcome of a {@link SearchRequest}.
 */
public sealed interface SearchResult {

    /**
     * A safe location was found.
     *
     * @param location      feet position; a fresh copy is returned on each access
     * @param biome         the biome at the location
     * @param attempts      candidates checked
     * @param elapsedMillis wall time from request to result
     * @param fromCache     whether it came from the pre-computed cache
     */
    record Found(@NotNull Location location, @NotNull NamespacedKey biome, int attempts, long elapsedMillis,
                 boolean fromCache) implements SearchResult {

        /**
         * Copies the location.
         */
        public Found {
            location = Objects.requireNonNull(location, "location").clone();
            Objects.requireNonNull(biome, "biome");
        }

        @Override
        public @NotNull Location location() {
            return location.clone();
        }
    }

    /**
     * Every candidate was rejected.
     *
     * @param attempts      candidates checked
     * @param rejections    how many candidates failed for each reason
     * @param elapsedMillis wall time from request to result
     */
    record NotFound(int attempts, @NotNull Map<RejectionReason, Integer> rejections, long elapsedMillis)
            implements SearchResult {

        /**
         * Copies the tally.
         */
        public NotFound {
            EnumMap<RejectionReason, Integer> copy = new EnumMap<>(RejectionReason.class);
            copy.putAll(rejections);
            rejections = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * The request was not run.
     *
     * @param reason why
     */
    record Refused(@NotNull RefusalReason reason) implements SearchResult {

        /**
         * Validates the reason.
         */
        public Refused {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Why a request was refused before searching. */
    enum RefusalReason {
        /** No loaded world has the requested UUID. */
        WORLD_NOT_FOUND,
        /** The world is not listed or not enabled in config.yml. */
        WORLD_DISABLED,
        /** The player already has a search queued or running. */
        ALREADY_SEARCHING,
        /** The queue is full. */
        QUEUE_FULL,
        /** The request was cancelled, for example because the player left. */
        CANCELLED,
        /** The plugin is disabling. */
        SHUTTING_DOWN
    }
}
