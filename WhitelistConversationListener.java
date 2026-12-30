package com.tamilgames.tgconnector.discord;

import com.tamilgames.tgconnector.TGConnector;
import com.tamilgames.tgconnector.data.WhitelistEntry;
import com.tamilgames.tgconnector.util.EmbedUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Drives the "!tg whitelist" DM questionnaire: Age -> MC ID -> Java/Bedrock ->
 * Version -> How they found the server. One question per message, in DMs only.
 */
public class WhitelistConversationListener extends ListenerAdapter {

    private enum Step { AGE, MC_ID, PLATFORM, VERSION, HOW_KNOW, DONE }

    private static class Session {
        Step step = Step.AGE;
        final WhitelistEntry entry;
        Session(WhitelistEntry entry) { this.entry = entry; }
    }

    private final TGConnector plugin;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public WhitelistConversationListener(TGConnector plugin) {
        this.plugin = plugin;
    }

    /** Called by CommandListener when someone types "!tg whitelist". */
    public void start(User user, MessageChannel origin) {
        if (sessions.containsKey(user.getId())) {
            dm(user, origin, "You already have a request in progress. Answer the question above, or type `cancel`.");
            return;
        }
        var existing = plugin.whitelist().getByDiscordId(user.getId());
        if (existing.isPresent() && "whitelisted".equalsIgnoreCase(existing.get().status)) {
            dm(user, origin, "You're already whitelisted! Use `!tg info` in the server to see your profile.");
            return;
        }

        sessions.put(user.getId(), new Session(new WhitelistEntry(user.getId(), user.getName())));
        dm(user, origin, "**Welcome to Tamil Games SMP whitelist!** One question at a time (type `cancel` to stop).\n\n**1) What is your age?**");
    }

    private void dm(User user, MessageChannel origin, String text) {
        user.openPrivateChannel()
                .flatMap(channel -> channel.sendMessage(text))
                .queue(ok -> origin.sendMessage(user.getAsMention() + " Check your DMs 📩").queue(),
                        fail -> {
                            sessions.remove(user.getId());
                            origin.sendMessage(user.getAsMention()
                                    + " I couldn't DM you. Enable direct messages for this server and try again.").queue();
                        });
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (event.getAuthor().isBot()) return;
        if (event.getChannelType() != ChannelType.PRIVATE) return;

        Session session = sessions.get(event.getAuthor().getId());
        if (session == null) return; // not mid-questionnaire, ignore

        String answer = event.getMessage().getContentRaw().trim();
        var dm = event.getChannel();

        if (answer.equalsIgnoreCase("cancel")) {
            sessions.remove(event.getAuthor().getId());
            dm.sendMessage("Request cancelled.").queue();
            return;
        }
        // Embed fields have a length limit; long answers used to crash the log post.
        if (answer.isEmpty() || answer.length() > 500) {
            dm.sendMessage("Please reply with a short text answer (max 500 characters).").queue();
            return;
        }

        switch (session.step) {
            case AGE -> {
                if (!answer.matches("\\d{1,2}")) {
                    dm.sendMessage("Please reply with just a number, e.g. `16`.").queue();
                    return;
                }
                int age = Integer.parseInt(answer);
                int minAge = plugin.getConfig().getInt("whitelist.minimum-age", 10);
                if (age < minAge) {
                    dm.sendMessage("Sorry, you must be at least " + minAge + " to join. Your request has been cancelled.").queue();
                    sessions.remove(event.getAuthor().getId());
                    return;
                }
                session.entry.age = answer;
                session.step = Step.MC_ID;
                dm.sendMessage("**2) What is your Minecraft ID (in-game username)?**").queue();
            }
            case MC_ID -> {
                if (!answer.matches("[A-Za-z0-9_. ]{3,32}")) {
                    dm.sendMessage("That doesn't look like a valid Minecraft username. Try again.").queue();
                    return;
                }
                boolean taken = plugin.whitelist().getByMcId(answer)
                        .filter(e -> !e.discordId.equals(event.getAuthor().getId()))
                        .isPresent();
                if (taken) {
                    dm.sendMessage("That username is already linked to another Discord account. Ask staff, or send a different one.").queue();
                    return;
                }
                session.entry.mcId = answer;
                session.step = Step.PLATFORM;
                dm.sendMessage("**3) Are you on Java or Bedrock?**").queue();
            }
            case PLATFORM -> {
                String lower = answer.toLowerCase(Locale.ROOT);
                if (!lower.contains("java") && !lower.contains("bedrock")) {
                    dm.sendMessage("Please answer `Java` or `Bedrock`.").queue();
                    return;
                }
                session.entry.platform = lower.contains("java") ? "Java" : "Bedrock";
                session.step = Step.VERSION;
                dm.sendMessage("**4) What Minecraft version are you playing on?** (e.g. 1.20.4)").queue();
            }
            case VERSION -> {
                session.entry.version = answer;
                session.step = Step.HOW_KNOW;
                dm.sendMessage("**5) How did you hear about Tamil Games MC?**").queue();
            }
            case HOW_KNOW -> {
                session.entry.howKnow = answer;
                session.entry.status = "pending";
                plugin.whitelist().save(session.entry);
                session.step = Step.DONE;

                dm.sendMessage("✅ Got it! Your request has been submitted — **you're in the queue**. "
                        + "Staff will review it soon.").queue();

                postLogEmbed(event.getAuthor(), session.entry);
                sessions.remove(event.getAuthor().getId());
            }
            default -> { /* no-op */ }
        }
    }

    private void postLogEmbed(User user, WhitelistEntry entry) {
        String channelId = plugin.getConfig().getString("channels.whitelist-log", "");
        if (channelId == null || !channelId.matches("\\d+") || plugin.discord().jda() == null) {
            plugin.getLogger().warning("channels.whitelist-log is not set, so staff got no request message.");
            return;
        }

        TextChannel channel = plugin.discord().jda().getTextChannelById(channelId);
        if (channel == null) {
            plugin.getLogger().warning("channels.whitelist-log is not a valid text channel ID.");
            return;
        }

        String prefix = plugin.getConfig().getString("discord.prefix", "!tg");
        EmbedBuilder eb = EmbedUtil.base(plugin, "📝 New Whitelist Request")
                .addField("Discord User", user.getAsMention() + " (`" + user.getId() + "`)", false)
                .addField("Age", safe(entry.age), true)
                .addField("Minecraft ID", safe(entry.mcId), true)
                .addField("Platform", safe(entry.platform), true)
                .addField("Version", safe(entry.version), true)
                .addField("How they found us", safe(entry.howKnow), false)
                .addField("Status", "🟡 Pending", true)
                .setFooter("Staff: use  " + prefix + " approve " + entry.mcId + "  or  " + prefix + " deny " + entry.mcId);

        channel.sendMessage(user.getAsMention()).addEmbeds(eb.build()).queue();
    }

    private String safe(String s) {
        return (s == null || s.isBlank()) ? "—" : s;
    }
}
