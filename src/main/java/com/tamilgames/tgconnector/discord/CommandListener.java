package com.tamilgames.tgconnector.discord;

import com.tamilgames.tgconnector.TGConnector;
import com.tamilgames.tgconnector.data.WhitelistEntry;
import com.tamilgames.tgconnector.util.EmbedUtil;
import com.tamilgames.tgconnector.util.PlayerLookup;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import org.bukkit.Bukkit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CommandListener extends ListenerAdapter {

    private final TGConnector plugin;

    /** message-id -> pending transfer, consumed by ButtonListener (or "confirm" typed in chat) */
    public static final ConcurrentHashMap<String, PendingPayment> PENDING_PAYMENTS = new ConcurrentHashMap<>();

    public static class PendingPayment {
        public final String senderDiscordId;
        public final UUID senderUuid;
        public final UUID targetUuid;
        public final String senderMcId;
        public final String targetMcId;
        public final double amount;
        public final String channelId;
        /** Set right after the confirm/cancel message is sent, so either consumption path
         *  (button click, or typing "confirm") can remove BOTH map entries and prevent the
         *  other path from double-spending on the same request afterwards. */
        public volatile String messageId;

        public PendingPayment(String senderDiscordId, UUID senderUuid, UUID targetUuid,
                               String senderMcId, String targetMcId, double amount, String channelId) {
            this.senderDiscordId = senderDiscordId;
            this.senderUuid = senderUuid;
            this.targetUuid = targetUuid;
            this.senderMcId = senderMcId;
            this.targetMcId = targetMcId;
            this.amount = amount;
            this.channelId = channelId;
        }
    }

    public CommandListener(TGConnector plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (event.getAuthor().isBot()) return;
        if (event.getChannelType() != ChannelType.TEXT) return;

        // Only obey the configured server, otherwise admins of any other server could approve.
        String guildId = plugin.getConfig().getString("discord.guild-id", "");
        if (guildId.matches("\\d+") && !guildId.equals(event.getGuild().getId())) return;

        String raw = event.getMessage().getContentRaw().trim();

        // Fallback confirmation path: typing "confirm" instead of clicking the button.
        if (raw.equalsIgnoreCase("confirm")) {
            String key = "chat:" + event.getChannel().getId() + ":" + event.getAuthor().getId();
            PendingPayment pending = PENDING_PAYMENTS.remove(key);
            if (pending != null) {
                if (pending.messageId != null) PENDING_PAYMENTS.remove(pending.messageId);
                PaymentExecutor.execute(plugin, event.getChannel(), pending);
            }
            return;
        }

        String prefix = plugin.getConfig().getString("discord.prefix", "!tg");
        if (!raw.toLowerCase().startsWith(prefix.toLowerCase())) return;
        if (raw.length() > prefix.length() && !Character.isWhitespace(raw.charAt(prefix.length()))) return;

        String[] args = raw.substring(prefix.length()).trim().split("\\s+");
        if (args.length == 0 || args[0].isBlank()) {
            sendHelp(event.getChannel(), null);
            return;
        }

        String sub = args[0].toLowerCase();
        MessageChannel channel = event.getChannel();

        switch (sub) {
            case "whitelist" -> handleWhitelist(event);
            case "balance", "bal" -> handleBalance(event);
            case "pay" -> handlePay(event, args);
            case "online" -> handleOnline(channel);
            case "info" -> handleInfo(event, args);
            case "approve" -> handleApprove(event, args, true);
            case "deny" -> handleApprove(event, args, false);
            case "help" -> sendHelp(channel, args.length > 1 ? args[1] : null);
            default -> channel.sendMessage("Unknown command. Try `" + prefix + " help`.").queue();
        }
    }

    // ---------------------------------------------------------- whitelist

    private void handleWhitelist(MessageReceivedEvent event) {
        String restrict = plugin.getConfig().getString("channels.whitelist-command-restrict", "any");
        if (!"any".equalsIgnoreCase(restrict) && !restrict.equals(event.getChannel().getId())) {
            event.getChannel().sendMessage("Please use that command in the designated channel.").queue();
            return;
        }
        plugin.discord().whitelistFlow().start(event.getAuthor(), event.getChannel());
    }

    // ---------------------------------------------------------- balance

    private void handleBalance(MessageReceivedEvent event) {
        if (!inEconomyChannel(event)) return;

        Optional<WhitelistEntry> entryOpt = plugin.whitelist().getByDiscordId(event.getAuthor().getId());
        if (entryOpt.isEmpty() || !"whitelisted".equalsIgnoreCase(entryOpt.get().status)) {
            event.getChannel().sendMessage("You need to be whitelisted first — use `!tg whitelist`.").queue();
            return;
        }
        if (!plugin.economy().isReady()) {
            event.getChannel().sendMessage("Economy plugin is not set up on the server yet.").queue();
            return;
        }

        WhitelistEntry entry = entryOpt.get();
        MessageChannel channel = event.getChannel();

        // Vault/Bukkit economy calls are only safe on the main server thread; PlayerLookup
        // resolves the player's UUID (async on first use, cached after) and hands back an
        // OfflinePlayer already on the main thread.
        PlayerLookup.resolve(plugin, entry, offlinePlayer -> {
            double bal = plugin.economy().getBalance(offlinePlayer);
            EmbedBuilder eb = EmbedUtil.base(plugin, "💰 Balance")
                    .addField("Player", entry.mcId, true)
                    .addField("Balance", plugin.economy().format(bal), true);
            channel.sendMessageEmbeds(eb.build()).queue();
        });
    }

    // ---------------------------------------------------------- pay

    private void handlePay(MessageReceivedEvent event, String[] args) {
        if (!inEconomyChannel(event)) return;

        if (event.getMessage().getMentions().getUsers().isEmpty() || args.length < 3) {
            event.getChannel().sendMessage("Usage: `!tg pay @player amount`").queue();
            return;
        }

        User targetUser = event.getMessage().getMentions().getUsers().get(0);
        double amount;
        try {
            amount = Double.parseDouble(args[args.length - 1]);
        } catch (NumberFormatException e) {
            event.getChannel().sendMessage("Amount must be a number, e.g. `!tg pay @player 100`.").queue();
            return;
        }
        if (!Double.isFinite(amount) || Math.round(amount * 100) <= 0) {
            event.getChannel().sendMessage("Amount must be greater than zero.").queue();
            return;
        }
        if (targetUser.getId().equals(event.getAuthor().getId())) {
            event.getChannel().sendMessage("You can't pay yourself.").queue();
            return;
        }
        if (!plugin.economy().isReady()) {
            event.getChannel().sendMessage("Economy plugin is not set up on the server yet.").queue();
            return;
        }

        Optional<WhitelistEntry> senderOpt = plugin.whitelist().getByDiscordId(event.getAuthor().getId());
        Optional<WhitelistEntry> targetOpt = plugin.whitelist().getByDiscordId(targetUser.getId());

        if (senderOpt.isEmpty() || !"whitelisted".equalsIgnoreCase(senderOpt.get().status)) {
            event.getChannel().sendMessage("You need to be whitelisted first — use `!tg whitelist`.").queue();
            return;
        }
        if (targetOpt.isEmpty() || !"whitelisted".equalsIgnoreCase(targetOpt.get().status)) {
            event.getChannel().sendMessage("That player isn't linked/whitelisted yet.").queue();
            return;
        }

        WhitelistEntry sender = senderOpt.get();
        WhitelistEntry target = targetOpt.get();
        MessageChannel channel = event.getChannel();
        String senderDiscordId = event.getAuthor().getId();
        double amountFinal = Math.round(amount * 100) / 100.0;

        PlayerLookup.resolve(plugin, sender, senderPlayer ->
                PlayerLookup.resolve(plugin, target, targetPlayer -> {
                    double senderBal = plugin.economy().getBalance(senderPlayer);
                    if (senderBal < amountFinal) {
                        channel.sendMessage("Insufficient balance. Your balance: "
                                + plugin.economy().format(senderBal)).queue();
                        return;
                    }

                    if (amountFinal < plugin.getConfig().getDouble("economy.confirm-above", 0)) {
                        PaymentExecutor.execute(plugin, channel, new PendingPayment(
                                senderDiscordId, senderPlayer.getUniqueId(), targetPlayer.getUniqueId(),
                                sender.mcId, target.mcId, amountFinal, channel.getId()));
                        return;
                    }

                    EmbedBuilder eb = EmbedUtil.base(plugin, "💸 Confirm Transfer")
                            .addField("From", sender.mcId, true)
                            .addField("To", target.mcId, true)
                            .addField("Amount", plugin.economy().format(amountFinal), true)
                            .setDescription("Click **Confirm** below, or type `confirm` in this channel within 60 seconds. "
                                    + "Click **Cancel** or ignore to cancel.");

                    channel.sendMessageEmbeds(eb.build())
                            .addComponents(ActionRow.of(
                                    Button.success("tgpay:confirm", "Confirm"),
                                    Button.danger("tgpay:cancel", "Cancel")
                            ))
                            .queue(msg -> {
                                PendingPayment pending = new PendingPayment(
                                        senderDiscordId, senderPlayer.getUniqueId(), targetPlayer.getUniqueId(),
                                        sender.mcId, target.mcId, amountFinal, channel.getId());
                                pending.messageId = msg.getId();
                                PENDING_PAYMENTS.put(msg.getId(), pending);
                                // also key by "channel:senderId" so a typed "confirm" can find it
                                PENDING_PAYMENTS.put("chat:" + channel.getId() + ":" + senderDiscordId, pending);

                                Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, () -> {
                                    PENDING_PAYMENTS.remove(msg.getId(), pending);
                                    PENDING_PAYMENTS.remove("chat:" + channel.getId() + ":" + senderDiscordId, pending);
                                }, 20L * 60);
                            });
                })
        );
    }

    // ---------------------------------------------------------- online

    private void handleOnline(MessageChannel channel) {
        // Bukkit.getOnlinePlayers() must be read on the main server thread.
        Bukkit.getScheduler().runTask(plugin, () -> {
            List<? extends org.bukkit.entity.Player> online = Bukkit.getOnlinePlayers().stream().toList();
            EmbedBuilder eb = EmbedUtil.base(plugin, "🟢 Online Players (" + online.size() + "/" + Bukkit.getMaxPlayers() + ")");
            if (online.isEmpty()) {
                eb.setDescription("Nobody is online right now.");
            } else {
                StringBuilder sb = new StringBuilder();
                int i = 1;
                for (var p : online) {
                    sb.append(i++).append(". ").append(p.getName()).append("\n");
                }
                eb.setDescription(sb.toString());
            }
            channel.sendMessageEmbeds(eb.build()).queue();
        });
    }

    // ---------------------------------------------------------- info

    private void handleInfo(MessageReceivedEvent event, String[] args) {
        User target = event.getMessage().getMentions().getUsers().isEmpty()
                ? event.getAuthor() : event.getMessage().getMentions().getUsers().get(0);

        Optional<WhitelistEntry> entryOpt = plugin.whitelist().getByDiscordId(target.getId());
        if (entryOpt.isEmpty()) {
            event.getChannel().sendMessage(target.getAsMention() + " has no whitelist record.").queue();
            return;
        }
        WhitelistEntry e = entryOpt.get();
        EmbedBuilder eb = EmbedUtil.base(plugin, "👤 Player Profile")
                .addField("Discord", target.getAsMention(), true)
                .addField("Minecraft ID", nz(e.mcId), true)
                .addField("Status", statusEmoji(e.status), true)
                .addField("Platform", nz(e.platform), true)
                .addField("Version", nz(e.version), true)
                .addField("How they found us", nz(e.howKnow), false);
        event.getChannel().sendMessageEmbeds(eb.build()).queue();
    }

    // ---------------------------------------------------------- approve/deny (staff)

    private void handleApprove(MessageReceivedEvent event, String[] args, boolean approve) {
        Member member = event.getMember();
        if (member == null || !member.hasPermission(net.dv8tion.jda.api.Permission.MANAGE_SERVER)) {
            event.getChannel().sendMessage("You don't have permission to do that.").queue();
            return;
        }
        if (args.length < 2) {
            event.getChannel().sendMessage("Usage: `!tg " + (approve ? "approve" : "deny") + " <mcid>`").queue();
            return;
        }
        String mcName = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        Optional<WhitelistEntry> entryOpt = plugin.whitelist().getByMcId(mcName);
        if (entryOpt.isEmpty()) {
            event.getChannel().sendMessage("No request found for `" + mcName + "`.").queue();
            return;
        }
        WhitelistEntry entry = entryOpt.get();
        entry.status = approve ? "whitelisted" : "denied";
        plugin.whitelist().save(entry);

        MessageChannel channel = event.getChannel();

        if (!approve) {
            // Denying also removes an earlier approval from the server whitelist.
            PlayerLookup.resolve(plugin, entry, offlinePlayer -> {
                offlinePlayer.setWhitelisted(false);
                channel.sendMessage("❌ Denied " + entry.mcId).queue();
            });
        } else if (plugin.getConfig().getBoolean("whitelist.auto-apply-on-approve", true)) {
            PlayerLookup.resolve(plugin, entry, offlinePlayer -> {
                offlinePlayer.setWhitelisted(true);
                channel.sendMessage("✅ Approved " + entry.mcId + " (added to the server whitelist)").queue();
            });
        } else {
            channel.sendMessage("✅ Approved " + entry.mcId).queue();
        }
    }

    // ---------------------------------------------------------- help

    private void sendHelp(MessageChannel channel, String specific) {
        String prefix = plugin.getConfig().getString("discord.prefix", "!tg");
        EmbedBuilder eb = EmbedUtil.base(plugin, "📖 TGConnector Help");

        if (specific != null) {
            switch (specific.toLowerCase()) {
                case "bal", "balance" -> eb.setDescription("`" + prefix + " balance` (or `bal`) — shows your in-game money balance.");
                case "pay" -> eb.setDescription("`" + prefix + " pay @player amount` — send money to another whitelisted player, with confirm/cancel.");
                case "whitelist" -> eb.setDescription("`" + prefix + " whitelist` — DMs you a short questionnaire to request access.");
                case "online" -> eb.setDescription("`" + prefix + " online` — lists everyone currently playing.");
                case "info" -> eb.setDescription("`" + prefix + " info @player` — shows a player's linked profile.");
                default -> eb.setDescription("No help entry for `" + specific + "`. Try `" + prefix + " help`.");
            }
            channel.sendMessageEmbeds(eb.build()).queue();
            return;
        }

        eb.setDescription("""
                `%s whitelist` — request access (answered via DM)
                `%s balance` / `%s bal` — check your balance
                `%s pay @player amount` — send money to another player
                `%s online` — list who's currently playing
                `%s info @player` — view a player's linked profile
                `%s help <command>` — details on one command
                """.formatted(prefix, prefix, prefix, prefix, prefix, prefix, prefix));
        channel.sendMessageEmbeds(eb.build()).queue();
    }

    // ---------------------------------------------------------- helpers

    private boolean inEconomyChannel(MessageReceivedEvent event) {
        String econChannel = plugin.getConfig().getString("channels.economy", "");
        if (econChannel == null || econChannel.isBlank() || "any".equalsIgnoreCase(econChannel)) return true;
        if (!econChannel.equals(event.getChannel().getId())) {
            event.getChannel().sendMessage("Please use that command in the designated economy channel.").queue();
            return false;
        }
        return true;
    }

    private String nz(String s) {
        return (s == null || s.isBlank()) ? "—" : s;
    }

    private String statusEmoji(String status) {
        if (status == null) return "—";
        return switch (status.toLowerCase()) {
            case "whitelisted" -> "🟢 Whitelisted";
            case "denied" -> "🔴 Denied";
            default -> "🟡 Pending";
        };
    }
}
