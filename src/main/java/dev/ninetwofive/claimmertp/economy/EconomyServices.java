package dev.ninetwofive.claimmertp.economy;

import org.bukkit.Server;
import org.jetbrains.annotations.NotNull;

/**
 * Picks the {@link EconomyService} without loading Vault classes unless Vault is enabled.
 */
public final class EconomyServices {

    /** Vault's plugin name. */
    public static final String VAULT = "Vault";

    private EconomyServices() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns a Vault-backed service if Vault is enabled, otherwise {@link NoEconomy}.
     *
     * @param server the server
     * @return the service
     */
    public static @NotNull EconomyService detect(@NotNull Server server) {
        if (!server.getPluginManager().isPluginEnabled(VAULT)) {
            return NoEconomy.INSTANCE;
        }
        try {
            return new VaultEconomy(server);
        } catch (LinkageError error) {
            return NoEconomy.INSTANCE;
        }
    }
}
