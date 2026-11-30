package dev.ninetwofive.claimmertp.gui;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Holder for one open biome selector. The listener recognises the menu by this holder rather than by
 * its title, so renamed titles or other plugins' menus can't be confused with it.
 */
public final class BiomeSelectorMenu implements InventoryHolder {

    private final UUID worldId;
    private final Map<Integer, NamespacedKey> slots;
    private Inventory inventory;

    BiomeSelectorMenu(@NotNull UUID worldId, @NotNull Map<Integer, NamespacedKey> slots) {
        this.worldId = Objects.requireNonNull(worldId, "worldId");
        this.slots = Map.copyOf(slots);
    }

    void attach(@NotNull Inventory inventory) {
        this.inventory = inventory;
    }

    /**
     * Returns the world the selected biome will be searched in.
     *
     * @return the world's UUID
     */
    public @NotNull UUID worldId() {
        return worldId;
    }

    /**
     * Returns the biome shown in a slot.
     *
     * @param slot the raw slot
     * @return the biome, or {@code null} for an empty slot
     */
    public @Nullable NamespacedKey biomeAt(int slot) {
        return slots.get(slot);
    }

    @Override
    public @NotNull Inventory getInventory() {
        if (inventory == null) {
            throw new IllegalStateException("menu inventory not created yet");
        }
        return inventory;
    }
}
