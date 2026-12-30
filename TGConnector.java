package com.tamilgames.tgconnector;

import com.tamilgames.tgconnector.data.WhitelistManager;
import com.tamilgames.tgconnector.discord.DiscordManager;
import com.tamilgames.tgconnector.economy.EconomyManager;
import com.tamilgames.tgconnector.stats.StatsEmbedTask;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

// NOTE: JavaPlugin does NOT implement CommandExecutor by itself. Bukkit's PluginCommand
// constructor does `(CommandExecutor) owner` on the plugin instance when /tgc is registered
// from plugin.yml, so without this interface the plugin throws a ClassCastException and
// fails to enable at all the moment the server tries to register the command.
public class TGConnector extends JavaPlugin implements CommandExecutor {

    private static TGConnector instance;

    private WhitelistManager whitelistManager;
    private EconomyManager economyManager;
    private DiscordManager discordManager;
    private StatsEmbedTask statsEmbedTask;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();

        this.whitelistManager = new WhitelistManager(this);
        this.economyManager = new EconomyManager(this);

        if (!economyManager.setup()) {
            getLogger().warning("Vault + an economy plugin (e.g. EssentialsX) were not found. "
                    + "!tg balance / !tg pay will not work until one is installed.");
        }

        this.discordManager = new DiscordManager(this);
        boolean started = discordManager.start();

        if (started) {
            this.statsEmbedTask = new StatsEmbedTask(this);
            statsEmbedTask.start();
        } else {
            getLogger().severe("Discord bot failed to start. Check discord.token and discord.guild-id in config.yml.");
        }
    }

    @Override
    public void onDisable() {
        if (statsEmbedTask != null) statsEmbedTask.stop();
        if (discordManager != null) discordManager.stop();
        if (whitelistManager != null) whitelistManager.saveNow();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("tgc")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                sender.sendMessage("§a[TGConnector] Config reloaded. Restart the plugin/server for Discord-side changes to fully apply.");
                return true;
            }
            sender.sendMessage("§e[TGConnector] Usage: /tgc reload");
            return true;
        }
        return false;
    }

    public static TGConnector get() {
        return instance;
    }

    public WhitelistManager whitelist() {
        return whitelistManager;
    }

    public EconomyManager economy() {
        return economyManager;
    }

    public DiscordManager discord() {
        return discordManager;
    }
}
