package dev.ninetwofive.claimmertp.settings;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code biome-selector} section.
 *
 * @param enabled whether biome targeting (GUI and arguments) is allowed
 * @param rows    GUI rows, 1..6
 * @param biomes  offered biomes in display order, with their icon
 */
public record BiomeSelectorSettings(boolean enabled, int rows, @NotNull Map<NamespacedKey, Material> biomes) {

    /**
     * Copies the biome map, keeping order.
     */
    public BiomeSelectorSettings {
        biomes = Collections.unmodifiableMap(new LinkedHashMap<>(biomes));
    }
}
