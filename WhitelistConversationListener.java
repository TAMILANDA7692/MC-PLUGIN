package com.tamilgames.tgconnector.discord;

import com.tamilgames.tgconnector.TGConnector;
import com.tamilgames.tgconnector.data.WhitelistEntry;
import com.tamilgames.tgconnector.util.EmbedUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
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
    public void start(User user) {
        if (sessions.containsKey(user.getId())) {
            user.openPrivateChannel().queue(dm ->
                    dm.sendMessage("You already have a whitelist request in progress — please answer the question above first.").queue());
            return;
        }
        var existing = plugin.whitelist().getByDiscordId(user.getId());
        if (existing.isPresent() && "whitelisted".equalsIgnoreCase(existing.get().status)) {
            user.openPrivateChannel().queue(dm ->
                    dm.sendMessage("You're already whitelisted! Use `!tg info @you` to see your profile.").queue());
            return;
        }

        WhitelistEntry entry = new WhitelistEntry(user.getId(), user.getName());
        sessions.put(user.getId(), new Session(entry));

        user.openPrivateChannel().queue(dm ->
                dm.sendMessage("**Welcome to Tamil Games SMP whitelist!** I'll ask you a few quick questions, one at a time.\n\n**1) What is your age?**")
                        .queue(ok -> {}, fail -> sessions.remove(user.getId()))
        );
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (event.getAuthor().isBot()) return;
        if (event.getChannelType() != ChannelType.PRIVATE) return;

        Session session = sessions.get(event.getAuthor().getId());
        if (session == null) return; // not mid-questionnaire, ignore

        String answer = event.getMessage().getContentRaw().trim();
        var dm = event.getChannel();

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
                if (answer.isEmpty() || answer.length() > 32) {
                    dm.sendMessage("That doesn't look like a valid Minecraft username. Try again.").queue();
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
        if (channelId == null || channelId.isBlank() || plugin.discord().jda() == null) return;

        TextChannel channel = plugin.discord().jda().getTextChannelById(channelId);
        if (channel == null) {
            plugin.getLogger().warning("channels.whitelist-log is not a valid text channel ID.");
            return;
        }

        EmbedBuilder eb = EmbedUtil.base(plugin, "📝 New Whitelist Request")
                .addField("Discord User", user.getAsMention() + " (`" + user.getId() + "`)", false)
                .addField("Age", safe(entry.age), true)
                .addField("Minecraft ID", safe(entry.mcId), true)
                .addField("Platform", safe(entry.platform), true)
                .addField("Version", safe(entry.version), true)
                .addField("How they found us", safe(entry.howKnow), false)
                .addField("Status", "🟡 Pending", true)
                .setFooter("Staff: use  !tg approve " + entry.mcId + "  or  !tg deny " + entry.mcId);

        channel.sendMessage(user.getAsMention()).addEmbeds(eb.build()).queue();
    }

    private String safe(String s) {
        return (s == null || s.isBlank()) ? "—" : s;
    }
}
