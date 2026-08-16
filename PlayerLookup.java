package com.tamilgames.tgconnector.util;

import com.tamilgames.tgconnector.TGConnector;
import com.tamilgames.tgconnector.data.WhitelistEntry;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Bukkit's Server#getOfflinePlayer(String name) is well-documented as a BLOCKING call —
 * if the name isn't already cached locally (usercache.json), it makes a synchronous request
 * to Mojang's API (commonly 150-800ms) before returning. That is exactly the situation for
 * every brand-new whitelist request, since the player has never joined this server before.
 *
 * To avoid freezing the main server thread on every "!tg balance" / "!tg pay" / approval:
 *  - the very first time we see a player, resolution happens on an async task, and the
 *    resulting UUID is cached in whitelist.yml
 *  - every call after that uses Bukkit.getOfflinePlayer(UUID), which is a pure local lookup
 *    and never touches the network
 *
 * The onMainThread callback always runs back on the main server thread, since Vault/Bukkit
 * player & economy APIs are not safe to call from arbitrary (e.g. JDA) threads.
 */
public class PlayerLookup {

    public static void resolve(TGConnector plugin, WhitelistEntry entry, Consumer<OfflinePlayer> onMainThread) {
        if (entry.mcUuid != null && !entry.mcUuid.isBlank()) {
            try {
                UUID uuid = UUID.fromString(entry.mcUuid);
                Bukkit.getScheduler().runTask(plugin, () -> onMainThread.accept(Bukkit.getOfflinePlayer(uuid)));
                return;
            } catch (IllegalArgumentException ignored) {
                // fall through and re-resolve if the stored UUID was somehow corrupted
            }
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            OfflinePlayer op = Bukkit.getOfflinePlayer(entry.mcId); // one-time possible network call, off main thread
            entry.mcUuid = op.getUniqueId().toString();
            plugin.whitelist().save(entry); // cache it so this never blocks again for this player
            Bukkit.getScheduler().runTask(plugin, () -> onMainThread.accept(op));
        });
    }
}
