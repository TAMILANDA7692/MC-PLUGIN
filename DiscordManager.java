package com.tamilgames.tgconnector.discord;

import com.tamilgames.tgconnector.TGConnector;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.cache.CacheFlag;

public class DiscordManager {

    private final TGConnector plugin;
    private JDA jda;
    private final WhitelistConversationListener whitelistFlow;

    public DiscordManager(TGConnector plugin) {
        this.plugin = plugin;
        this.whitelistFlow = new WhitelistConversationListener(plugin);
    }

    public boolean start() {
        String token = plugin.getConfig().getString("discord.token", "");
        if (token.isBlank() || token.equals("PUT_YOUR_BOT_TOKEN_HERE")) {
            plugin.getLogger().severe("discord.token is not set in config.yml");
            return false;
        }

        // Without a server ID, staff of ANY server that invites the bot could approve players.
        if (!plugin.getConfig().getString("discord.guild-id", "").matches("\\d+")) {
            plugin.getLogger().severe("discord.guild-id is not set in config.yml");
            return false;
        }

        try {
            jda = JDABuilder.createDefault(token)
                    .enableIntents(
                            GatewayIntent.GUILD_MESSAGES,
                            GatewayIntent.MESSAGE_CONTENT,
                            GatewayIntent.DIRECT_MESSAGES,
                            GatewayIntent.GUILD_MEMBERS
                    )
                    .disableCache(CacheFlag.VOICE_STATE, CacheFlag.ACTIVITY, CacheFlag.EMOJI, CacheFlag.STICKER)
                    .addEventListeners(
                            new CommandListener(plugin),
                            whitelistFlow,
                            new ButtonListener(plugin)
                    )
                    .build();
            jda.awaitReady();
            plugin.getLogger().info("Discord bot connected as " + jda.getSelfUser().getAsTag());
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("Failed to start Discord bot: " + e.getMessage());
            return false;
        }
    }

    public void stop() {
        if (jda != null) {
            jda.shutdown();
            try {
                if (!jda.awaitShutdown(java.time.Duration.ofSeconds(5))) jda.shutdownNow();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                jda.shutdownNow();
            }
        }
    }

    public JDA jda() {
        return jda;
    }

    public WhitelistConversationListener whitelistFlow() {
        return whitelistFlow;
    }
}
