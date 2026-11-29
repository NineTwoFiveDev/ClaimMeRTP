package dev.ninetwofive.claimmertp.sign;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.search.SearchSource;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.settings.SignSettings;
import dev.ninetwofive.claimmertp.teleport.RtpOptions;
import dev.ninetwofive.claimmertp.teleport.RtpTargets;
import dev.ninetwofive.claimmertp.teleport.TeleportService;
import dev.ninetwofive.claimmertp.util.Text;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Creates, uses and protects RTP signs.
 *
 * <p>An RTP sign stores its target in the sign's persistent data ({@code claimmertp:rtp_world} and
 * {@code claimmertp:rtp_biome}), so the visible text can be restyled freely. Signs are waxed so players
 * can't edit them. Only holders of {@value #ADMIN_PERMISSION} can break an RTP sign or the blocks next to
 * it, and explosions, fire and pistons leave them alone.</p>
 *
 * <p>All handlers run on the thread that owns the sign's region.</p>
 */
public final class RtpSignListener implements Listener {

    /** Permission to create and break RTP signs. */
    public static final String ADMIN_PERMISSION = "claimmertp.admin.sign";
    /** Permission to use RTP signs. */
    public static final String USE_PERMISSION = "claimmertp.sign.use";

    private static final BlockFace[] NEIGHBOURS = {
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private final Server server;
    private final TaskScheduler scheduler;
    private final Supplier<RtpSettings> settings;
    private final Messages messages;
    private final TeleportService teleports;
    private final Predicate<NamespacedKey> biomeExists;
    private final NamespacedKey worldKey;
    private final NamespacedKey biomeKey;

    /**
     * Creates the listener.
     *
     * @param plugin      owning plugin, for persistent data keys
     * @param scheduler   the scheduler
     * @param settings    current settings
     * @param messages    message renderer
     * @param teleports   the teleport service
     * @param biomeExists whether the server knows a biome
     */
    public RtpSignListener(@NotNull Plugin plugin, @NotNull TaskScheduler scheduler,
                           @NotNull Supplier<RtpSettings> settings, @NotNull Messages messages,
                           @NotNull TeleportService teleports, @NotNull Predicate<NamespacedKey> biomeExists) {
        this.server = plugin.getServer();
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.teleports = Objects.requireNonNull(teleports, "teleports");
        this.biomeExists = Objects.requireNonNull(biomeExists, "biomeExists");
        this.worldKey = new NamespacedKey(plugin, "rtp_world");
        this.biomeKey = new NamespacedKey(plugin, "rtp_biome");
    }

    /**
     * Turns a sign whose first line is the create tag into an RTP sign.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignChange(@NotNull SignChangeEvent event) {
        RtpSettings snapshot = settings.get();
        SignSettings signs = snapshot.signs();
        if (!signs.enabled() || !signs.createTag().equalsIgnoreCase(plain(event.line(0)))) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission(ADMIN_PERMISSION)) {
            messages.send(player, "general.no-permission");
            event.setCancelled(true);
            return;
        }

        String worldName = plain(event.line(1));
        World world = worldName.isEmpty() ? event.getBlock().getWorld() : server.getWorld(worldName);
        if (world == null || snapshot.enabledWorld(world.getName()).isEmpty()) {
            messages.send(player, "sign.invalid-world",
                    Placeholder.unparsed("world", worldName.isEmpty() ? event.getBlock().getWorld().getName() : worldName));
            event.setCancelled(true);
            return;
        }

        String biomeText = plain(event.line(2));
        NamespacedKey biome = null;
        if (!biomeText.isEmpty()) {
            biome = RtpSettings.biomeKey(biomeText);
            RtpTargets.BiomeCheck check = biome == null ? RtpTargets.BiomeCheck.UNKNOWN
                    : RtpTargets.checkBiome(snapshot, biome, biomeExists);
            if (check != RtpTargets.BiomeCheck.OK) {
                messages.send(player, RtpTargets.messageRoute(check), Placeholder.unparsed("biome", biomeText));
                event.setCancelled(true);
                return;
            }
        }

        List<Component> lines = render(signs, world.getName(), biome);
        for (int i = 0; i < 4; i++) {
            event.line(i, i < lines.size() ? lines.get(i) : Component.empty());
        }

        String targetWorld = world.getName();
        String targetBiome = biome == null ? null : biome.asString();
        Location location = event.getBlock().getLocation();
        // The server writes the edited text after this event, so tag the block entity a tick later.
        scheduler.runAtLocationLater(location, () -> tag(location.getBlock(), targetWorld, targetBiome), 1L);
        messages.send(player, "sign.created", Placeholder.unparsed("world", targetWorld));
    }

    /**
     * Starts an RTP when a player right-clicks an RTP sign.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(@NotNull PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !Tag.ALL_SIGNS.isTagged(block.getType())) {
            return;
        }
        Target target = target(block);
        if (target == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        RtpSettings snapshot = settings.get();
        SignSettings signs = snapshot.signs();
        if (!signs.enabled()) {
            messages.send(player, "sign.disabled");
            return;
        }
        if (!player.hasPermission(USE_PERMISSION)) {
            messages.send(player, "general.no-permission");
            return;
        }
        World world = server.getWorld(target.world());
        if (world == null || snapshot.enabledWorld(target.world()).isEmpty()) {
            messages.send(player, "sign.invalid-world", Placeholder.unparsed("world", target.world()));
            return;
        }
        Set<NamespacedKey> biomes = Set.of();
        if (target.biome() != null) {
            NamespacedKey biome = RtpSettings.biomeKey(target.biome());
            RtpTargets.BiomeCheck check = biome == null ? RtpTargets.BiomeCheck.UNKNOWN
                    : RtpTargets.checkBiome(snapshot, biome, biomeExists);
            if (check != RtpTargets.BiomeCheck.OK) {
                messages.send(player, RtpTargets.messageRoute(check), Placeholder.unparsed("biome", target.biome()));
                return;
            }
            biomes = Set.of(biome);
        }
        teleports.request(player, new RtpOptions(world, biomes, SearchSource.SIGN,
                signs.applyWarmup(), signs.applyCooldown(), signs.applyCost()));
    }

    /**
     * Lets only sign admins break RTP signs or the blocks holding them up.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(@NotNull BlockBreakEvent event) {
        Block block = event.getBlock();
        boolean isSign = isRtpSign(block);
        if (!isSign && !supportsRtpSign(block)) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission(ADMIN_PERMISSION)) {
            event.setCancelled(true);
            messages.send(player, "general.no-permission");
            return;
        }
        if (isSign) {
            messages.send(player, "sign.removed");
        }
    }

    /**
     * Keeps RTP signs from burning.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(@NotNull BlockBurnEvent event) {
        if (isRtpSign(event.getBlock()) || supportsRtpSign(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /**
     * Keeps RTP signs and their supports out of block explosions.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(@NotNull BlockExplodeEvent event) {
        event.blockList().removeIf(this::isProtected);
    }

    /**
     * Keeps RTP signs and their supports out of entity explosions.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(@NotNull EntityExplodeEvent event) {
        event.blockList().removeIf(this::isProtected);
    }

    /**
     * Stops pistons moving the blocks that hold RTP signs.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(@NotNull BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isProtected)) {
            event.setCancelled(true);
        }
    }

    /**
     * Stops pistons moving the blocks that hold RTP signs.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(@NotNull BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isProtected)) {
            event.setCancelled(true);
        }
    }

    private boolean isProtected(@NotNull Block block) {
        return isRtpSign(block) || supportsRtpSign(block);
    }

    private boolean supportsRtpSign(@NotNull Block block) {
        for (BlockFace face : NEIGHBOURS) {
            Block neighbour = block.getRelative(face);
            if (Tag.ALL_SIGNS.isTagged(neighbour.getType()) && isRtpSign(neighbour)) {
                return true;
            }
        }
        return false;
    }

    private boolean isRtpSign(@NotNull Block block) {
        return Tag.ALL_SIGNS.isTagged(block.getType()) && target(block) != null;
    }

    private @Nullable Target target(@NotNull Block block) {
        BlockState state = block.getState(false);
        if (!(state instanceof Sign sign)) {
            return null;
        }
        PersistentDataContainer data = sign.getPersistentDataContainer();
        String world = data.get(worldKey, PersistentDataType.STRING);
        if (world == null) {
            return null;
        }
        return new Target(world, data.get(biomeKey, PersistentDataType.STRING));
    }

    private void tag(@NotNull Block block, @NotNull String world, @Nullable String biome) {
        if (!(block.getState() instanceof Sign sign)) {
            return;
        }
        PersistentDataContainer data = sign.getPersistentDataContainer();
        data.set(worldKey, PersistentDataType.STRING, world);
        if (biome == null) {
            data.remove(biomeKey);
        } else {
            data.set(biomeKey, PersistentDataType.STRING, biome);
        }
        sign.setWaxed(true);
        sign.update(true, false);
    }

    private @NotNull List<Component> render(@NotNull SignSettings signs, @NotNull String world,
                                            @Nullable NamespacedKey biome) {
        String biomeName;
        if (biome != null) {
            biomeName = Text.displayName(biome);
        } else {
            Component any = messages.render("biome.any");
            biomeName = any == null ? "Any biome" : PlainTextComponentSerializer.plainText().serialize(any);
        }
        return signs.lines().stream()
                .map(line -> messages.parse(line, Placeholder.unparsed("world", world),
                        Placeholder.unparsed("biome", biomeName)))
                .toList();
    }

    private static @NotNull String plain(@Nullable Component line) {
        return line == null ? "" : PlainTextComponentSerializer.plainText().serialize(line).trim();
    }

    private record Target(@NotNull String world, @Nullable String biome) {
    }
}
