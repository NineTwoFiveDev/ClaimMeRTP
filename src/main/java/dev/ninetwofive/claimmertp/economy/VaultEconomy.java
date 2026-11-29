package dev.ninetwofive.claimmertp.economy;

import java.util.Locale;
import java.util.Objects;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link EconomyService} backed by Vault.
 *
 * <p>The Vault {@link Economy} provider is looked up on every call, so an economy plugin that loads after
 * ClaimMeRTP, or is reloaded, is picked up without a restart. This is the only class that references
 * Vault; {@link EconomyServices} loads it only when Vault is enabled.</p>
 */
final class VaultEconomy implements EconomyService {

    private final Server server;

    VaultEconomy(@NotNull Server server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    private @Nullable Economy economy() {
        RegisteredServiceProvider<Economy> registration = server.getServicesManager().getRegistration(Economy.class);
        if (registration == null) {
            return null;
        }
        Economy economy = registration.getProvider();
        return economy.isEnabled() ? economy : null;
    }

    @Override
    public boolean isAvailable() {
        return economy() != null;
    }

    @Override
    public double balance(@NotNull OfflinePlayer player) {
        Economy economy = economy();
        return economy == null ? 0.0 : economy.getBalance(player);
    }

    @Override
    public boolean withdraw(@NotNull OfflinePlayer player, double amount) {
        Economy economy = economy();
        if (economy == null || amount <= 0 || !economy.has(player, amount)) {
            return false;
        }
        EconomyResponse response = economy.withdrawPlayer(player, amount);
        return response != null && response.transactionSuccess();
    }

    @Override
    public boolean deposit(@NotNull OfflinePlayer player, double amount) {
        Economy economy = economy();
        if (economy == null || amount <= 0) {
            return false;
        }
        EconomyResponse response = economy.depositPlayer(player, amount);
        return response != null && response.transactionSuccess();
    }

    @Override
    public @NotNull String format(double amount) {
        Economy economy = economy();
        return economy == null ? String.format(Locale.ROOT, "%.2f", amount) : economy.format(amount);
    }
}
