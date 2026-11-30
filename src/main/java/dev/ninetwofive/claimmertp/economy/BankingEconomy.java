package dev.ninetwofive.claimmertp.economy;

import dev.ninetwofive.banking.api.Banking;
import dev.ninetwofive.banking.api.Economy;
import java.math.BigDecimal;
import java.util.Locale;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link EconomyService} backed by NineTwoFiveBanking.
 *
 * <p>The economy is looked up on every call, so a reload of NineTwoFiveBanking is picked up without a restart.
 * This is the only class that references the banking API; {@link EconomyServices} loads it only when
 * NineTwoFiveBanking is enabled. Banking's withdraw checks the balance and takes the money in one atomic step,
 * so a player is never charged into the negative.</p>
 */
final class BankingEconomy implements EconomyService {

    private static @Nullable Economy economy() {
        return Banking.economyOrNull();
    }

    @Override
    public boolean isAvailable() {
        return economy() != null;
    }

    @Override
    public double balance(@NotNull OfflinePlayer player) {
        Economy economy = economy();
        return economy == null ? 0.0 : economy.balance(player.getUniqueId()).doubleValue();
    }

    @Override
    public boolean withdraw(@NotNull OfflinePlayer player, double amount) {
        Economy economy = economy();
        return economy != null && amount > 0
                && economy.withdraw(player.getUniqueId(), toDecimal(amount)).isSuccess();
    }

    @Override
    public boolean deposit(@NotNull OfflinePlayer player, double amount) {
        Economy economy = economy();
        return economy != null && amount > 0
                && economy.deposit(player.getUniqueId(), toDecimal(amount)).isSuccess();
    }

    @Override
    public @NotNull String format(double amount) {
        Economy economy = economy();
        return economy == null ? String.format(Locale.ROOT, "%.2f", amount) : economy.format(toDecimal(amount));
    }

    /** {@code BigDecimal.valueOf} uses the double's shortest text form, so 0.1 becomes 0.1, not 0.1000000000000000055. */
    private static BigDecimal toDecimal(double amount) {
        return BigDecimal.valueOf(amount);
    }
}
