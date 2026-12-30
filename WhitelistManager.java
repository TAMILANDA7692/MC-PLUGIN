package com.tamilgames.tgconnector.data;

import com.tamilgames.tgconnector.TGConnector;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Stores whitelist request/response data in whitelist.yml, keyed by Discord user ID.
 * This file is meant to double as a lightweight "database" the user can later migrate
 * into a real DB (MySQL/SQLite) without changing the shape of the data.
 */
public class WhitelistManager {

    private final TGConnector plugin;
    private final File file;
    private YamlConfiguration yaml;
    private final Map<String, WhitelistEntry> entries = new LinkedHashMap<>();

    public WhitelistManager(TGConnector plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "whitelist.yml");
        load();
    }

    private void load() {
        if (!file.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                file.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Could not create whitelist.yml: " + e.getMessage());
            }
        }
        yaml = YamlConfiguration.loadConfiguration(file);
        entries.clear();
        if (yaml.isConfigurationSection("players")) {
            for (String discordId : yaml.getConfigurationSection("players").getKeys(false)) {
                String path = "players." + discordId + ".";
                WhitelistEntry e = new WhitelistEntry(discordId, yaml.getString(path + "discord-username"));
                e.age = yaml.getString(path + "age");
                e.mcId = yaml.getString(path + "mc-id");
                e.mcUuid = yaml.getString(path + "mc-uuid");
                e.platform = yaml.getString(path + "platform");
                e.version = yaml.getString(path + "version");
                e.howKnow = yaml.getString(path + "how-know");
                e.status = yaml.getString(path + "status", "pending");
                e.timestamp = yaml.getString(path + "timestamp");
                entries.put(discordId, e);
            }
        }
    }

    public synchronized void save(WhitelistEntry entry) {
        entries.put(entry.discordId, entry);
        String path = "players." + entry.discordId + ".";
        yaml.set(path + "discord-username", entry.discordUsername);
        yaml.set(path + "discord-id", entry.discordId);
        yaml.set(path + "age", entry.age);
        yaml.set(path + "mc-id", entry.mcId);
        yaml.set(path + "mc-uuid", entry.mcUuid);
        yaml.set(path + "platform", entry.platform);
        yaml.set(path + "version", entry.version);
        yaml.set(path + "how-know", entry.howKnow);
        yaml.set(path + "status", entry.status);
        if (entry.timestamp == null) entry.timestamp = Instant.now().toString();
        yaml.set(path + "timestamp", entry.timestamp);
        saveNow();
    }

    public synchronized void saveNow() {
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save whitelist.yml: " + e.getMessage());
        }
    }

    public synchronized Optional<WhitelistEntry> getByDiscordId(String discordId) {
        return Optional.ofNullable(entries.get(discordId));
    }

    public synchronized Optional<WhitelistEntry> getByMcId(String mcId) {
        return entries.values().stream()
                .filter(e -> e.mcId != null && e.mcId.equalsIgnoreCase(mcId))
                .findFirst();
    }

    public synchronized Map<String, WhitelistEntry> all() {
        return new LinkedHashMap<>(entries);
    }
}
