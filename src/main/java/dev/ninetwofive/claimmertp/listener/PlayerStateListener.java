package dev.ninetwofive.claimmertp.listener;

import dev.ninetwofive.claimmertp.teleport.TeleportService;
import dev.ninetwofive.claimmertp.teleport.WarmupManager;
import dev.ninetwofive.claimmertp.zone.ZoneManager;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Connects player events to warmups, arrival protection and cleanup.
 *
 * <ul>
 *   <li>Moving or being teleported away cancels a warmup (per {@code warmup.cancel-on-move}).</li>
 *   <li>Damage is cancelled during arrival protection, and otherwise cancels a warmup
 *       (per {@code warmup.cancel-on-damage}).</li>
 *   <li>Attacking something ends the attacker's arrival protection, so it can't be used in a fight.</li>
 *   <li>Dying or quitting cancels the RTP (refunding as configured) and drops per-player state.</li>
 * </ul>
 *
 * <p>Every handler runs on the affected player's thread.</p>
 */
public final class PlayerStateListener implements Listener {

    private final TeleportService teleports;
    private final WarmupManager warmups;
    private final ZoneManager zones;

    /**
     * Creates the listener.
     *
     * @param teleports the teleport service
     * @param warmups   the warmup manager
     * @param zones     the zone manager, for selection cleanup
     */
    public PlayerStateListener(@NotNull TeleportService teleports, @NotNull WarmupManager warmups,
                               @NotNull ZoneManager zones) {
        this.teleports = Objects.requireNonNull(teleports, "teleports");
        this.warmups = Objects.requireNonNull(warmups, "warmups");
        this.zones = Objects.requireNonNull(zones, "zones");
    }

    /**
     * Cancels the warmup when the player moves too far.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(@NotNull PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()
                && from.getWorld() == to.getWorld()) {
            return; // head rotation only
        }
        warmups.handleMove(event.getPlayer(), to);
    }

    /**
     * Cancels the warmup when something else teleports the player.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(@NotNull PlayerTeleportEvent event) {
        warmups.handleMove(event.getPlayer(), event.getTo());
    }

    /**
     * Cancels damage during arrival protection.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageProtect(@NotNull EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && teleports.isProtected(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * Cancels the warmup on damage that went through.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(@NotNull EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && event.getFinalDamage() > 0) {
            warmups.handleDamage(player);
        }
    }

    /**
     * Ends the attacker's arrival protection.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(@NotNull EntityDamageByEntityEvent event) {
        UUID attacker = attackerOf(event.getDamager());
        if (attacker != null) {
            teleports.clearProtection(attacker);
        }
    }

    /**
     * Cancels the RTP when the player dies.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(@NotNull PlayerDeathEvent event) {
        teleports.cancel(event.getPlayer().getUniqueId());
    }

    /**
     * Cancels the RTP and drops per-player state.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(@NotNull PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        teleports.cancel(id);
        teleports.clearProtection(id);
        zones.clearSelection(id);
    }

    private static @Nullable UUID attackerOf(@NotNull Entity damager) {
        if (damager instanceof Player player) {
            return player.getUniqueId();
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter.getUniqueId();
        }
        return null;
    }
}
