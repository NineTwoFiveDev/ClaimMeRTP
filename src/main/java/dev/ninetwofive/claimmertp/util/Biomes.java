package dev.ninetwofive.claimmertp.util;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.NotNull;

/**
 * Biome registry lookups. Biomes are data-driven, so datapack biomes count too.
 */
public final class Biomes {

    private Biomes() {
    }

    /**
     * Returns whether the server has a biome with this key.
     *
     * @param key the biome key
     * @return {@code true} if the biome exists
     */
    public static boolean exists(@NotNull NamespacedKey key) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).get(key) != null;
    }
}
