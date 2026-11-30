package dev.ninetwofive.claimmertp.claim;

import java.util.logging.Logger;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Picks the {@link ClaimProvider} for the running server without loading ClaimMe classes unless
 * ClaimMe is actually enabled.
 */
public final class ClaimProviders {

    /** ClaimMe's plugin name. */
    public static final String CLAIMME = "ClaimMe";

    private ClaimProviders() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the ClaimMe provider if ClaimMe is enabled with a compatible API, otherwise the no-op one.
     *
     * @param plugin any plugin, used to reach the plugin manager
     * @param logger where to explain why ClaimMe could not be used
     * @return the provider
     */
    public static @NotNull ClaimProvider detect(@NotNull Plugin plugin, @NotNull Logger logger) {
        if (!plugin.getServer().getPluginManager().isPluginEnabled(CLAIMME)) {
            return NoopClaimProvider.INSTANCE;
        }
        try {
            ClaimProvider provider = ClaimMeClaimProvider.lookup();
            if (provider != null) {
                return provider;
            }
            logger.warning("ClaimMe is installed but does not provide API version "
                    + ClaimMeClaimProvider.REQUIRED_API_VERSION + " or newer. Update ClaimMe to 1.1.0+; "
                    + "claim avoidance is disabled until then.");
        } catch (LinkageError error) {
            logger.warning("ClaimMe is installed but its API could not be loaded (" + error
                    + "). Update ClaimMe to 1.1.0+; claim avoidance is disabled until then.");
        }
        return NoopClaimProvider.INSTANCE;
    }
}
