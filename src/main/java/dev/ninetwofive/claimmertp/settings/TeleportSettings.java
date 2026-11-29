package dev.ninetwofive.claimmertp.settings;

import java.util.Objects;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code teleport} section: what happens on arrival.
 *
 * @param invulnerabilitySeconds damage immunity after landing, 0..60
 * @param resetFallDistance      clear fall distance and velocity on arrival
 * @param preloadRadius          neighbouring chunks loaded before teleporting, 0..3
 * @param soundEnabled           play a sound on arrival
 * @param sound                  the sound key
 * @param soundVolume            volume, 0..10
 * @param soundPitch             pitch, 0.5..2
 * @param titleEnabled           show the arrival title
 * @param titleFadeInMs          title fade-in
 * @param titleStayMs            title stay
 * @param titleFadeOutMs         title fade-out
 */
public record TeleportSettings(int invulnerabilitySeconds, boolean resetFallDistance, int preloadRadius,
                               boolean soundEnabled, @NotNull NamespacedKey sound, float soundVolume, float soundPitch,
                               boolean titleEnabled, long titleFadeInMs, long titleStayMs, long titleFadeOutMs) {

    /**
     * Validates the sound key.
     */
    public TeleportSettings {
        Objects.requireNonNull(sound, "sound");
    }
}
