package dev.ninetwofive.claimmertp.economy;

import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Money for RTP costs. Implementations wrap NineTwoFiveBanking or do nothing.
 *
 * <p><b>Thread:</b> call these from the player's own thread (the entity scheduler), or the global
 * thread for offline players. Economy plugins written for Folia expect that; others expect the main
 * thread, which is the same thing on Paper.</p>
 */
public interface EconomyService {

    /**
     * Returns whether an economy is installed and ready.
     *
     * @return {@code true} if charges can be made
     */
    boolean isAvailable();

    /**
     * Returns a player's balance.
     *
     * @param player the player
     * @return the balance, or 0 if unavailable
     */
    double balance(@NotNull OfflinePlayer player);

    /**
     * Takes money from a player.
     *
     * @param player the player
     * @param amount a positive amount
     * @return {@code true} if the full amount was taken
     */
    boolean withdraw(@NotNull OfflinePlayer player, double amount);

    /**
     * Gives money to a player.
     *
     * @param player the player
     * @param amount a positive amount
     * @return {@code true} if it was paid
     */
    boolean deposit(@NotNull OfflinePlayer player, double amount);

    /**
     * Formats an amount the way the economy plugin does, for example {@code $100.00}.
     *
     * @param amount the amount
     * @return the formatted amount
     */
    @NotNull String format(double amount);
}
