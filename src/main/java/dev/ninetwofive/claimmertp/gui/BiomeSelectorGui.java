package dev.ninetwofive.claimmertp.gui;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.search.SearchSource;
import dev.ninetwofive.claimmertp.settings.BiomeSelectorSettings;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.teleport.RtpOptions;
import dev.ninetwofive.claimmertp.teleport.RtpTargets;
import dev.ninetwofive.claimmertp.teleport.TeleportService;
import dev.ninetwofive.claimmertp.util.Text;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

/**
 * The biome selector: a chest menu with one icon per configured biome. Clicking an icon starts an RTP
 * to that biome with the normal warmup, cooldown and cost.
 *
 * <p>Inventory events fire on the clicking player's own thread (their region on Folia), which is also
 * where {@link TeleportService#request} must be called.</p>
 */
public final class BiomeSelectorGui implements Listener {

    /** Permission to pick a biome. */
    public static final String PERMISSION = "claimmertp.biome";

    private final Server server;
    private final TaskScheduler scheduler;
    private final Supplier<RtpSettings> settings;
    private final Messages messages;
    private final TeleportService teleports;
    private final Predicate<NamespacedKey> biomeExists;

    /**
     * Creates the GUI.
     *
     * @param server      the server, for world lookups
     * @param scheduler   the scheduler
     * @param settings    current settings
     * @param messages    message renderer
     * @param teleports   the teleport service
     * @param biomeExists whether the server knows a biome
     */
    public BiomeSelectorGui(@NotNull Server server, @NotNull TaskScheduler scheduler,
                            @NotNull Supplier<RtpSettings> settings, @NotNull Messages messages,
                            @NotNull TeleportService teleports, @NotNull Predicate<NamespacedKey> biomeExists) {
        this.server = Objects.requireNonNull(server, "server");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.teleports = Objects.requireNonNull(teleports, "teleports");
        this.biomeExists = Objects.requireNonNull(biomeExists, "biomeExists");
    }

    /**
     * Opens the selector for a player. Safe to call from any thread; the menu opens on the player's thread.
     *
     * @param player the player
     * @param world  the world to search in, already resolved with {@link RtpTargets#resolveWorld}
     * @return {@code true} if the menu will open, {@code false} if it was refused (a message was sent)
     */
    public boolean open(@NotNull Player player, @NotNull World world) {
        RtpSettings snapshot = settings.get();
        BiomeSelectorSettings gui = snapshot.biomeSelector();
        if (!gui.enabled()) {
            messages.send(player, "biome.disabled");
            return false;
        }
        if (!player.hasPermission(PERMISSION)) {
            messages.send(player, "biome.no-permission");
            return false;
        }
        Runnable show = () -> {
            if (player.isOnline()) {
                player.openInventory(build(player, world, snapshot).getInventory());
            }
        };
        if (scheduler.isOwnedByCurrentRegion(player)) {
            show.run();
        } else {
            scheduler.runAtEntity(player, show, null);
        }
        return true;
    }

    private @NotNull BiomeSelectorMenu build(@NotNull Player player, @NotNull World world,
                                             @NotNull RtpSettings snapshot) {
        BiomeSelectorSettings gui = snapshot.biomeSelector();
        int size = gui.rows() * 9;
        Map<Integer, NamespacedKey> slots = new HashMap<>();
        List<ItemStack> icons = new ArrayList<>();
        for (Map.Entry<NamespacedKey, Material> entry : gui.biomes().entrySet()) {
            if (icons.size() >= size) {
                break;
            }
            NamespacedKey biome = entry.getKey();
            if (RtpTargets.checkBiome(snapshot, biome, biomeExists) != RtpTargets.BiomeCheck.OK) {
                continue;
            }
            slots.put(icons.size(), biome);
            icons.add(icon(player, biome, entry.getValue()));
        }
        BiomeSelectorMenu menu = new BiomeSelectorMenu(world.getUID(), slots);
        Component title = messages.render(player, "biome.gui-title", Placeholder.unparsed("world", world.getName()));
        Inventory inventory = server.createInventory(menu, size,
                title == null ? Component.text("Choose a biome") : title);
        for (int slot = 0; slot < icons.size(); slot++) {
            inventory.setItem(slot, icons.get(slot));
        }
        menu.attach(inventory);
        return menu;
    }

    private @NotNull ItemStack icon(@NotNull Player viewer, @NotNull NamespacedKey biome, @NotNull Material material) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        String display = Text.displayName(biome);
        Component title = messages.render(viewer, "biome.item-name", Placeholder.unparsed("biome", display));
        if (title != null) {
            meta.displayName(title.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        List<Component> lore = new ArrayList<>();
        for (Component line : messages.renderLines(viewer, "biome.item-lore", Placeholder.unparsed("biome", display))) {
            lore.add(line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    /**
     * Handles a click in the selector.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(@NotNull InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof BiomeSelectorMenu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        NamespacedKey biome = menu.biomeAt(event.getRawSlot());
        if (biome == null) {
            return;
        }
        // Closing inside the click handler can desync the client; do it on the next tick.
        scheduler.runAtEntityLater(player, player::closeInventory, null, 1L);

        RtpSettings snapshot = settings.get();
        if (!player.hasPermission(PERMISSION)) {
            messages.send(player, "biome.no-permission");
            return;
        }
        RtpTargets.BiomeCheck check = RtpTargets.checkBiome(snapshot, biome, biomeExists);
        if (check != RtpTargets.BiomeCheck.OK) {
            messages.send(player, RtpTargets.messageRoute(check), Placeholder.unparsed("biome", Text.displayName(biome)));
            return;
        }
        World world = server.getWorld(menu.worldId());
        if (world == null || snapshot.enabledWorld(world.getName()).isEmpty()) {
            messages.send(player, "rtp.world-disabled",
                    Placeholder.unparsed("world", world == null ? "?" : world.getName()));
            return;
        }
        teleports.request(player, new RtpOptions(world, Set.of(biome), SearchSource.BIOME_SELECTOR, true, true, true));
    }

    /**
     * Stops items being dragged into the selector.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(@NotNull InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof BiomeSelectorMenu) {
            event.setCancelled(true);
        }
    }
}
