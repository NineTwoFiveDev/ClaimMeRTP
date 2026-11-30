package dev.ninetwofive.claimmertp.safety;

import java.util.Objects;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * The outcome of checking one candidate column.
 */
public sealed interface SafetyVerdict {

    /**
     * A safe landing spot.
     *
     * @param location feet position, centred on the block
     * @param biome    the biome at the feet
     */
    record Safe(@NotNull Location location, @NotNull NamespacedKey biome) implements SafetyVerdict {

        /**
         * Copies the location so callers can't mutate it.
         */
        public Safe {
            location = Objects.requireNonNull(location, "location").clone();
            Objects.requireNonNull(biome, "biome");
        }

        @Override
        public @NotNull Location location() {
            return location.clone();
        }
    }

    /**
     * The column was rejected.
     *
     * @param reason why
     */
    record Unsafe(@NotNull RejectionReason reason) implements SafetyVerdict {

        /**
         * Validates the reason.
         */
        public Unsafe {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Returns a rejection verdict.
     *
     * @param reason why
     * @return the verdict
     */
    static @NotNull SafetyVerdict reject(@NotNull RejectionReason reason) {
        return new Unsafe(reason);
    }
}
