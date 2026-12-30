# 🎮 TGConnector: Beginner Guide

Connects a **Paper server (Java Edition)** to Discord: whitelist requests,
balance, pay, online list and live server status.

## 📁 Where each file goes

Folder names must match exactly. `J` means
`src/main/java/com/tamilgames/tgconnector`

| Folder | Files |
|---|---|
| (top) | `pom.xml`, `README.md` |
| `.github/workflows` | `build.yml` |
| `src/main/resources` | `plugin.yml`, `config.yml` |
| `J` | `TGConnector.java` |
| `J/data` | `WhitelistEntry.java`, `WhitelistManager.java` |
| `J/discord` | `ButtonListener.java`, `CommandListener.java`, `DiscordManager.java`, `PaymentExecutor.java`, `WhitelistConversationListener.java` |
| `J/economy` | `EconomyManager.java` |
| `J/stats` | `StatsEmbedTask.java` |
| `J/util` | `EmbedUtil.java`, `PlayerLookup.java` |

## 🛠 Step 1: Upload to GitHub

1. Create a new repository on github.com.
2. Unzip the project on your device.
3. Tap **Add file → Upload files** and upload `pom.xml`, `README.md` and the `src` folder (a computer is easiest for folders).
4. The `.github` folder is hidden and often gets skipped. Tap **Add file → Create new file**, type `.github/workflows/build.yml` as the name, paste the code, and commit.

On a phone, use **Create new file** for every file and type the full path.

## 🛠 Step 2: Get the jar

1. Open the **Actions** tab.
2. Open **Build TGConnector** and wait for a green tick ✅.
3. Download **TGConnector** under **Artifacts** and unzip it.

A red cross means it failed. Open it, open the red step, and copy the first `ERROR` lines.

## 🤖 Step 3: Make the Discord bot

1. Go to https://discord.com/developers/applications and choose **New Application**.
2. **Bot** tab: copy the token. Turn on **Message Content Intent** and **Server Members Intent**.
3. **OAuth2 → URL Generator**: tick `bot`, then Send Messages, Embed Links, Read Message History. Open the link to invite it.

⚠️ Never put your real token on GitHub. Type it only into the config on your server.

## 🖥 Step 4: Install

1. Use a **Paper** server that runs on Java 25 (Minecraft 26.2 or newer).
2. Install **Vault** and **EssentialsX**.
3. Put `TGConnector.jar` in `plugins`, start once, then stop.
4. Edit `plugins/TGConnector/config.yml`.
5. Run `whitelist on` in the server console, then start the server.

## ⚙️ Settings you must change

Turn on Discord **Developer Mode** (Settings → Advanced) to copy IDs.

| Setting | What to put |
|---|---|
| `discord.token` | Bot token (required) |
| `discord.guild-id` | Your Discord server ID (required) |
| `channels.whitelist-log` | Staff channel ID |
| `channels.stats` | Status channel ID |
| `channels.economy` | Channel ID, or `any` |
| `server.ip` / `server.port` | Your server address |

## 💬 Commands

| Command | What it does |
|---|---|
| `!tg whitelist` | Ask to join (answer in DMs) |
| `!tg approve <name>` | Staff (Manage Server): accept |
| `!tg deny <name>` | Staff: reject |
| `!tg balance` | Show your money |
| `!tg pay @player 100` | Send money |
| `!tg online` | Who is playing |
| `!tg info @player` | Player profile |
| `!tg help` | All commands |

## ⚠️ Good to know

- Bedrock players (Geyser/Floodgate) may not be added by `approve`. Add them with `fwhitelist add <name>` in the console.
- Restart the server after changing Discord settings.
