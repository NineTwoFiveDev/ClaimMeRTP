package dev.ninetwofive.claimmertp.claim;

import java.util.Collection;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A {@link ClaimProvider} that follows ClaimMe being enabled, disabled or reloaded at runtime.
 *
 * <p>Register it as a listener. It re-detects the provider whenever ClaimMe enables or disables, so a
 * ClaimMe reload or late install never leaves the search engine reading a stale, emptied index.</p>
 */
public final class ClaimProviderHolder implements ClaimProvider, Listener {

    private final Plugin plugin;
    private final Logger logger;
    private volatile ClaimProvider current;

    /**
     * Creates the holder and detects the provider immediately.
     *
     * @param plugin the owning plugin
     */
    public ClaimProviderHolder(@NotNull Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.logger = plugin.getLogger();
        this.current = ClaimProviders.detect(plugin, logger);
    }

    /**
     * Returns the provider currently in use.
     *
     * @return the active provider
     */
    public @NotNull ClaimProvider current() {
        return current;
    }

    /**
     * Re-detects when ClaimMe enables.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(@NotNull PluginEnableEvent event) {
        if (ClaimProviders.CLAIMME.equals(event.getPlugin().getName())) {
            current = ClaimProviders.detect(plugin, logger);
            logger.info("ClaimMe enabled; claim provider is now " + current.name() + ".");
        }
    }

    /**
     * Falls back to the no-op provider when ClaimMe disables.
     *
     * @param event the event
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(@NotNull PluginDisableEvent event) {
        if (ClaimProviders.CLAIMME.equals(event.getPlugin().getName())) {
            current = NoopClaimProvider.INSTANCE;
            logger.warning("ClaimMe disabled; claim avoidance is off until it is enabled again.");
        }
    }

    @Override
    public @NotNull String name() {
        return current.name();
    }

    @Override
    public boolean isActive() {
        return current.isActive();
    }

    @Override
    public boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                  @Nullable UUID ignoreOwner) {
        return current.hasClaimWithin(worldId, chunkX, chunkZ, radius, ignoreOwner);
    }

    @Override
    public @NotNull Collection<ChunkPos> claimedChunksNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius,
                                                           @Nullable UUID ignoreOwner) {
        return current.claimedChunksNear(worldId, chunkX, chunkZ, radius, ignoreOwner);
    }

    @Override
    public int maxQueryRadius() {
        return current.maxQueryRadius();
    }

    @Override
    public long dataVersion() {
        return current.dataVersion();
    }
}
