package dev.ninetwofive.claimmertp.util;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.List;
import org.bukkit.Keyed;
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

    /**
     * Returns every biome key on the server, sorted.
     *
     * @return the keys
     */
    public static @NotNull List<NamespacedKey> keys() {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).stream()
                .map(Keyed::getKey)
                .sorted()
                .toList();
    }

    /**
     * Returns the short form of a biome key: {@code desert} for {@code minecraft:desert}, otherwise the
     * full key.
     *
     * @param key the key
     * @return the text players type
     */
    public static @NotNull String shortName(@NotNull NamespacedKey key) {
        return NamespacedKey.MINECRAFT.equals(key.getNamespace()) ? key.getKey() : key.asString();
    }
}
