package com.tamilgames.tgconnector.data;

public class WhitelistEntry {

    public String discordId;
    public String discordUsername;
    public String age;
    public String mcId;
    /** Cached Mojang UUID for mcId, resolved once so later lookups never hit the network. */
    public String mcUuid;
    public String platform;   // Java / Bedrock
    public String version;
    public String howKnow;
    public String status;     // pending / whitelisted / denied
    public String timestamp;

    public WhitelistEntry() {
    }

    public WhitelistEntry(String discordId, String discordUsername) {
        this.discordId = discordId;
        this.discordUsername = discordUsername;
        this.status = "pending";
    }
}
