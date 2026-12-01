package dev.ninetwofive.claimmertp.economy;

import org.bukkit.Server;
import org.jetbrains.annotations.NotNull;

/**
 * Picks the {@link EconomyService} without loading NineTwoFiveBanking classes unless it is enabled.
 */
public final class EconomyServices {

    /** NineTwoFiveBanking's plugin name. */
    public static final String BANKING = "NineTwoFiveBanking";

    private EconomyServices() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns a NineTwoFiveBanking-backed service if NineTwoFiveBanking is enabled, otherwise {@link NoEconomy}.
     *
     * @param server the server
     * @return the service
     */
    public static @NotNull EconomyService detect(@NotNull Server server) {
        if (!server.getPluginManager().isPluginEnabled(BANKING)) {
            return NoEconomy.INSTANCE;
        }
        try {
            return new BankingEconomy();
        } catch (LinkageError error) {
            return NoEconomy.INSTANCE;
        }
    }
}
