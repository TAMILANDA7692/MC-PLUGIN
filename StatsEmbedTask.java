package com.tamilgames.tgconnector.stats;

import com.tamilgames.tgconnector.TGConnector;
import com.tamilgames.tgconnector.util.EmbedUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.ErrorResponse;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Keeps ONE message in the configured stats channel up to date, like DiscordSRV's
 * server-status embed: online/max, TPS, server name, ip, port, and a small footer icon.
 */
public class StatsEmbedTask {

    private final TGConnector plugin;
    private final File messageIdFile;
    private BukkitTask task;
    private String messageId;

    public StatsEmbedTask(TGConnector plugin) {
        this.plugin = plugin;
        this.messageIdFile = new File(plugin.getDataFolder(), "stats-message-id.txt");
        loadMessageId();
    }

    private void loadMessageId() {
        try {
            if (messageIdFile.exists()) {
                messageId = Files.readString(messageIdFile.toPath(), StandardCharsets.UTF_8).trim();
                if (messageId.isBlank()) messageId = null;
            }
        } catch (IOException e) {
            messageId = null;
        }
    }

    private void saveMessageId(String id) {
        this.messageId = id;
        try {
            Files.writeString(messageIdFile.toPath(), id, StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not persist stats-message-id.txt: " + e.getMessage());
        }
    }

    public void start() {
        String channelId = plugin.getConfig().getString("channels.stats", "");
        if (channelId == null || !channelId.matches("\\d+")) {
            plugin.getLogger().warning("channels.stats is not set - live stats embed disabled.");
            return;
        }
        long interval = Math.max(30, plugin.getConfig().getLong("stats.update-interval-seconds", 60));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, interval * 20L);
    }

    public void stop() {
        if (task != null) task.cancel();
    }

    private void tick() {
        // TPS and player count must be read on the main thread.
        double tps = readTps();
        int online = Bukkit.getOnlinePlayers().size();
        int max = Bukkit.getMaxPlayers();

        String name = plugin.getConfig().getString("server.name", "Minecraft Server");
        String ip = plugin.getConfig().getString("server.ip", "");
        int port = plugin.getConfig().getInt("server.port", 25565);
        String footerImg = plugin.getConfig().getString("server.footer-image-url", "");

        EmbedBuilder eb = EmbedUtil.base(plugin, "🟢 " + name)
                .addField("Players", online + " / " + max, true)
                .addField("TPS", formatTps(tps), true)
                .addField("Address", "`" + ip + (port != 25565 ? ":" + port : "") + "`", false)
                .setFooter(name, footerImg.isBlank() ? null : footerImg);

        String channelId = plugin.getConfig().getString("channels.stats", "");
        TextChannel channel = plugin.discord().jda() == null ? null : plugin.discord().jda().getTextChannelById(channelId);
        if (channel == null) return;

        if (messageId == null) {
            channel.sendMessageEmbeds(eb.build()).queue(msg -> saveMessageId(msg.getId()));
        } else {
            channel.editMessageEmbedsById(messageId, eb.build()).queue(
                    ok -> {},
                    fail -> {
                        if (fail instanceof ErrorResponseException e
                                && e.getErrorResponse() == ErrorResponse.UNKNOWN_MESSAGE) {
                            messageId = null; // posted again on the next tick
                        } else {
                            plugin.getLogger().warning("Stats update failed: " + fail.getMessage());
                        }
                    }
            );
        }
    }

    private double readTps() {
        try {
            // Paper exposes Server#getTPS(); falls back gracefully on plain Spigot builds.
            double[] tps = Bukkit.getServer().getTPS();
            return tps[0];
        } catch (Throwable t) {
            return -1;
        }
    }

    private String formatTps(double tps) {
        if (tps < 0) return "N/A (requires Paper)";
        return String.format("%.2f", Math.min(tps, 20.0));
    }
}
