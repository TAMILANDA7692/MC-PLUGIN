package com.tamilgames.tgconnector.economy;

import com.tamilgames.tgconnector.TGConnector;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * Thin wrapper around Vault's Economy service. Callers are expected to pass already-resolved
 * OfflinePlayer objects (see PlayerLookup) so this class never has to do its own name->UUID
 * lookups, which is what used to risk blocking the main thread.
 */
public class EconomyManager {

    private final TGConnector plugin;
    private Economy economy;

    public EconomyManager(TGConnector plugin) {
        this.plugin = plugin;
    }

    public boolean setup() {
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        RegisteredServiceProvider<Economy> rsp = plugin.getServer()
                .getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    public boolean isReady() {
        return economy != null || setup();
    }

    public double getBalance(OfflinePlayer player) {
        return economy.getBalance(player);
    }

    public String format(double amount) {
        String symbol = plugin.getConfig().getString("economy.currency-symbol", "");
        return symbol + String.format("%,.2f", amount);
    }

    /**
     * Attempts to move money from one linked MC account to another. Must be called on the
     * main server thread. Returns null on success, or an error message on failure.
     */
    public String transfer(OfflinePlayer from, OfflinePlayer to, double amount) {
        if (!Double.isFinite(amount) || amount <= 0) return "Amount must be greater than zero.";

        if (!economy.has(from, amount)) {
            return "Insufficient balance.";
        }

        EconomyResponse withdraw = economy.withdrawPlayer(from, amount);
        if (!withdraw.transactionSuccess()) {
            return "Withdraw failed: " + withdraw.errorMessage;
        }

        EconomyResponse deposit = economy.depositPlayer(to, amount);
        if (!deposit.transactionSuccess()) {
            // roll back
            economy.depositPlayer(from, amount);
            return "Deposit failed, transaction rolled back: " + deposit.errorMessage;
        }

        return null;
    }
}
