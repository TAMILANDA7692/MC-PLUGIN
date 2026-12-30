package com.tamilgames.tgconnector.discord;

import com.tamilgames.tgconnector.TGConnector;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;

public class ButtonListener extends ListenerAdapter {

    private final TGConnector plugin;

    public ButtonListener(TGConnector plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent event) {
        String id = event.getComponentId();
        if (!id.startsWith("tgpay:")) return;

        String messageId = event.getMessageId();
        CommandListener.PendingPayment pending = CommandListener.PENDING_PAYMENTS.get(messageId);

        if (pending == null) {
            event.reply("This payment request has expired.").setEphemeral(true).queue();
            return;
        }
        if (!pending.senderDiscordId.equals(event.getUser().getId())) {
            event.reply("Only the person who initiated this payment can confirm or cancel it.").setEphemeral(true).queue();
            return;
        }

        if (!CommandListener.PENDING_PAYMENTS.remove(messageId, pending)) return;
        CommandListener.PENDING_PAYMENTS.remove("chat:" + pending.channelId + ":" + pending.senderDiscordId);

        // NOTE: an interaction can only be acknowledged ONCE. editComponents(...) below IS the
        // acknowledgement (equivalent to deferEdit()+edit), so any further response to the user
        // must go through event.getHook() (a "followup"), never a second event.reply(...).
        if (id.equals("tgpay:confirm")) {
            event.editComponents(ActionRow.of(Button.success("tgpay:confirm", "Confirmed ✔").asDisabled())).queue();
            PaymentExecutor.execute(plugin, event.getChannel(), pending);
        } else {
            event.editComponents(ActionRow.of(Button.danger("tgpay:cancel", "Cancelled ✖").asDisabled())).queue();
            event.getHook().sendMessage("Transfer cancelled.").setEphemeral(true).queue();
        }
    }
}
