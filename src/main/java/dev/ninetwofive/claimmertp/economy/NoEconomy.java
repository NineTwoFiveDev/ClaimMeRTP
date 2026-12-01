package dev.ninetwofive.claimmertp.economy;

import java.util.Locale;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Used when NineTwoFiveBanking is missing. Never charges, so RTP is free.
 */
public final class NoEconomy implements EconomyService {

    /** The shared instance. */
    public static final NoEconomy INSTANCE = new NoEconomy();

    private NoEconomy() {
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public double balance(@NotNull OfflinePlayer player) {
        return 0.0;
    }

    @Override
    public boolean withdraw(@NotNull OfflinePlayer player, double amount) {
        return false;
    }

    @Override
    public boolean deposit(@NotNull OfflinePlayer player, double amount) {
        return false;
    }

    @Override
    public @NotNull String format(double amount) {
        return String.format(Locale.ROOT, "%.2f", amount);
    }
}
