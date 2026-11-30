package dev.ninetwofive.claimmertp.zone;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.search.SearchSource;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.settings.ZoneSettings;
import dev.ninetwofive.claimmertp.sign.RtpSignListener;
import dev.ninetwofive.claimmertp.teleport.RtpOptions;
import dev.ninetwofive.claimmertp.teleport.RtpTargets;
import dev.ninetwofive.claimmertp.teleport.TeleportService;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Starts an RTP when a player walks into an RTP zone.
 *
 * <p>Only the step from outside a zone to inside triggers, so a player left standing in a zone after a
 * failed search isn't retried on every step. Each player can trigger at most once per
 * {@code zones.trigger-cooldown-seconds}. Move events fire on the player's region thread, which is where
 * the teleport request is made.</p>
 */
public final class ZoneListener implements Listener {

    private final Server server;
    private final Supplier<RtpSettings> settings;
    private final Messages messages;
    private final TeleportService teleports;
    private final ZoneManager zones;
    private final Predicate<NamespacedKey> biomeExists;
    private final LongSupplier clock;
    private final Map<UUID, Long> lastTrigger = new ConcurrentHashMap<>();

    /**
     * Creates the listener.
     *
     * @param server      the server, for world lookups
     * @param settings    current settings
     * @param messages    message renderer
     * @param teleports   the teleport service
     * @param zones       the zones
     * @param biomeExists whether the server knows a biome
     */
    public ZoneListener(@NotNull Server server, @NotNull Supplier<RtpSettings> settings, @NotNull Messages messages,
                        @NotNull TeleportService teleports, @NotNull ZoneManager zones,
                        @NotNull Predicate<NamespacedKey> biomeExists) {
        this.server = Objects.requireNonNull(server, "server");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.teleports = Objects.requireNonNull(teleports, "teleports");
        this.zones = Objects.requireNonNull(zones, "zones");
        this.biomeExists = Objects.requireNonNull(biomeExists, "biomeExists");
        this.clock = System::nanoTime;
    }

    /**
     * Checks block-to-block moves for zone entry.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(@NotNull PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ() && from.getWorld() == to.getWorld()) {
            return;
        }
        World world = to.getWorld();
        if (world == null || !zones.hasZones(world.getName())) {
            return;
        }
        RtpSettings snapshot = settings.get();
        ZoneSettings config = snapshot.zones();
        if (!config.enabled()) {
            return;
        }
        RtpZone zone = zones.zoneAt(world.getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
        if (zone == null) {
            return;
        }
        World fromWorld = from.getWorld();
        if (fromWorld != null && zone.contains(fromWorld.getName(), from.getBlockX(), from.getBlockY(), from.getBlockZ())) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission(RtpSignListener.USE_PERMISSION) || teleports.isBusy(player.getUniqueId())
                || !takeTrigger(player.getUniqueId(), config.triggerCooldownSeconds())) {
            return;
        }

        World target = server.getWorld(zone.targetWorld());
        if (target == null || snapshot.enabledWorld(zone.targetWorld()).isEmpty()) {
            messages.send(player, "zone.invalid-world", Placeholder.unparsed("world", zone.targetWorld()));
            return;
        }
        Set<NamespacedKey> biomes = Set.of();
        if (zone.biome() != null) {
            NamespacedKey biome = RtpSettings.biomeKey(zone.biome());
            RtpTargets.BiomeCheck check = biome == null ? RtpTargets.BiomeCheck.UNKNOWN
                    : RtpTargets.checkBiome(snapshot, biome, biomeExists);
            if (check != RtpTargets.BiomeCheck.OK) {
                messages.send(player, RtpTargets.messageRoute(check), Placeholder.unparsed("biome", zone.biome()));
                return;
            }
            biomes = Set.of(biome);
        }
        messages.send(player, "zone.entered", Placeholder.unparsed("zone", zone.name()));
        teleports.request(player, new RtpOptions(target, biomes, SearchSource.ZONE,
                config.applyWarmup(), config.applyCooldown(), config.applyCost()));
    }

    /**
     * Forgets a player's trigger time.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(@NotNull PlayerQuitEvent event) {
        lastTrigger.remove(event.getPlayer().getUniqueId());
    }

    private boolean takeTrigger(@NotNull UUID playerId, int cooldownSeconds) {
        long now = clock.getAsLong();
        long gap = TimeUnit.SECONDS.toNanos(cooldownSeconds);
        boolean[] allowed = {false};
        lastTrigger.compute(playerId, (id, last) -> {
            if (last == null || now - last >= gap) {
                allowed[0] = true;
                return now;
            }
            return last;
        });
        return allowed[0];
    }
}
