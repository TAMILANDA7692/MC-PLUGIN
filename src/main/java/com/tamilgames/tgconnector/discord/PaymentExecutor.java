package com.tamilgames.tgconnector.discord;

import com.tamilgames.tgconnector.TGConnector;
import com.tamilgames.tgconnector.util.EmbedUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

public class PaymentExecutor {

    public static void execute(TGConnector plugin, MessageChannel channel, CommandListener.PendingPayment p) {
        // Both UUIDs were already resolved (and cached) back when the payment was requested,
        // so these OfflinePlayer lookups are local-only and safe to do directly on the main thread.
        Bukkit.getScheduler().runTask(plugin, () -> {
            OfflinePlayer from = Bukkit.getOfflinePlayer(p.senderUuid);
            OfflinePlayer to = Bukkit.getOfflinePlayer(p.targetUuid);

            String error = plugin.economy().transfer(from, to, p.amount);
            EmbedBuilder eb;
            if (error == null) {
                eb = EmbedUtil.base(plugin, "✅ Transfer Complete")
                        .addField("From", p.senderMcId, true)
                        .addField("To", p.targetMcId, true)
                        .addField("Amount", plugin.economy().format(p.amount), true);
            } else {
                eb = EmbedUtil.error(plugin, "❌ Transfer Failed")
                        .setDescription(error);
            }
            channel.sendMessageEmbeds(eb.build()).queue();
        });
    }
}
