package com.tamilgames.tgconnector.util;

import com.tamilgames.tgconnector.TGConnector;
import net.dv8tion.jda.api.EmbedBuilder;

import java.awt.Color;

public class EmbedUtil {

    public static EmbedBuilder base(TGConnector plugin, String title) {
        return new EmbedBuilder()
                .setTitle(title)
                .setColor(colorFrom(plugin.getConfig().getString("messages.embed-color", "#2ECC71")))
                .setTimestamp(java.time.Instant.now());
    }

    public static EmbedBuilder error(TGConnector plugin, String title) {
        return new EmbedBuilder()
                .setTitle(title)
                .setColor(colorFrom(plugin.getConfig().getString("messages.error-color", "#E74C3C")))
                .setTimestamp(java.time.Instant.now());
    }

    public static Color colorFrom(String hex) {
        try {
            return Color.decode(hex);
        } catch (Exception e) {
            return new Color(46, 204, 113);
        }
    }
}
