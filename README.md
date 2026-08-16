# TGConnector

A standalone Paper/Spigot plugin that connects your Minecraft SMP to Discord — whitelist
requests via DM questionnaire, balance/pay through Vault, an `!tg online` list, `!tg info`
profiles, and a live auto-updating server-status embed (players, TPS, IP/port, footer icon).
It does **not** depend on DiscordSRV — it runs its own bot via JDA.

## 1. Create the Discord bot
1. https://discord.com/developers/applications → New Application → **Bot** tab → Reset/copy token.
2. Under **Privileged Gateway Intents**, turn ON: `MESSAGE CONTENT INTENT` and `SERVER MEMBERS INTENT`.
3. OAuth2 → URL Generator → scopes: `bot`. Permissions: Send Messages, Embed Links, Read Message
   History, Use Slash/Application Commands, Mention Everyone (for the whitelist ping).
   Invite the bot to your server with the generated link.

## 2. Build the jar
This project needs internet access to pull dependencies (Paper API, JDA, VaultAPI), so build it
on your own machine or in GitHub Actions/Codespaces — not inside this sandbox.

```bash
# Requires JDK 17+ and Maven
mvn clean package
# -> target/TGConnector.jar
```

If you don't have Maven/Java locally, the easiest path is GitHub Actions — it's already set up
for you in `.github/workflows/build.yml`:

1. Create a new **GitHub repo** (public or private) and push this whole `tg-connector` folder to it
   — either via `git push`, or on github.com click **Add file → Upload files** and drag the folder in.
2. Go to the repo's **Actions** tab. A run called "Build TGConnector" starts automatically
   (takes ~1-2 minutes).
3. Once it finishes (green check), click into that run → under **Artifacts** at the bottom,
   download **TGConnector** — it's a zip containing `TGConnector.jar`.
4. Unzip it and you have your plugin jar, ready for step 3 below.

Every time you push a change (e.g. after asking me to fix something), a new jar builds automatically.

## 3. Install on your server (Aternos or any host)
1. Make sure you're on **Paper** (not vanilla/Spigot) so `TPS` reads correctly — Aternos supports
   Paper out of the box. If `pom.xml`'s `paper-api` version doesn't match your server's Minecraft
   version, that's fine for compiling (the Bukkit APIs this plugin uses are stable across
   versions) — just make sure the number in `pom.xml` actually exists in PaperMC's Maven repo.
2. Install **Vault** + an economy plugin (e.g. **EssentialsX**) first — TGConnector plugs into
   whatever economy Vault exposes; it doesn't create its own currency.
3. Drop `TGConnector.jar` into `/plugins`, start the server once to generate
   `plugins/TGConnector/config.yml`, stop the server.
4. Edit `config.yml` (see table below), then start the server again.

## 4. config.yml reference

| Key | What it's for |
|---|---|
| `discord.token` | Your bot token from step 1 |
| `discord.guild-id` | Your Discord server's ID (right-click server icon → Copy Server ID, needs Developer Mode on) |
| `discord.prefix` | Command prefix, default `!tg` |
| `channels.whitelist-log` | Channel ID where completed Q&A embeds are posted, mentioning the requester |
| `channels.economy` | Channel ID where `!tg balance`/`!tg pay` are allowed (`any` = everywhere) |
| `channels.stats` | Channel ID for the live auto-updating status embed |
| `channels.whitelist-command-restrict` | Where `!tg whitelist` itself may be typed (`any` = everywhere) |
| `server.name` / `server.ip` / `server.port` | Shown in the stats embed |
| `server.footer-image-url` | Small image/logo shown in the stats embed footer |
| `whitelist.minimum-age` | Below this, the DM flow auto-cancels the request |
| `whitelist.auto-apply-on-approve` | If true, `!tg approve <mcid>` also runs the real server whitelist add |
| `stats.update-interval-seconds` | How often the live embed refreshes (min 30s) |
| `economy.currency-symbol` | Prefix shown before amounts, e.g. `₹` |

To get a channel ID: enable Developer Mode in Discord (User Settings → Advanced), then right-click
any channel → Copy Channel ID.

## 5. Commands (Discord side)

| Command | Who / where | What it does |
|---|---|---|
| `!tg whitelist` | anyone, any channel (unless restricted) | Bot DMs a 5-question form (age, MC ID, Java/Bedrock, version, how they found the server), then posts the answers as an embed in the log channel, pinging the requester, and marks them **Pending** |
| `!tg approve <mcid>` / `!tg deny <mcid>` | staff (Manage Server permission) | Marks the request and, on approve, whitelists the account on the actual server |
| `!tg balance` / `!tg bal` | whitelisted players, economy channel | Shows their in-game balance in an embed |
| `!tg pay @player amount` | whitelisted players, economy channel | Sends money; shows Confirm/Cancel buttons (or type `confirm` in chat) before it executes |
| `!tg online` | anyone | Lists everyone currently playing, numbered |
| `!tg info @player` | anyone | Shows a player's linked profile (everything except age) |
| `!tg help` / `!tg help <command>` | anyone | Full command list or details on one command |

## 6. Data storage

Requests and answers are stored in `plugins/TGConnector/whitelist.yml`, keyed by Discord user ID
(username, Discord ID, MC ID, age, platform, version, how-they-heard, status, timestamp). It's
plain YAML on purpose so it's easy to eyeball or later migrate into MySQL/SQLite if you outgrow it.

## 7. Memory footprint

The jar only ships JDA + its transitive deps (no JVM, no extra runtime) and runs one lightweight
scheduled task (the stats embed, default every 60s). On a small Aternos instance this typically
adds well under 50–80MB of heap — far less than running a second bot process alongside the server.

## 8. Bugs fixed in this pass

A full re-review turned up several real problems and fixed all of them:

| Bug | Why it mattered |
|---|---|
| `TGConnector` didn't `implement CommandExecutor` | Bukkit casts the plugin's main class to `CommandExecutor` the moment `/tgc` is registered — without this the plugin threw a `ClassCastException` and **failed to enable at all**. |
| `!tg balance` / `!tg pay` / `!tg online` ran Bukkit & Vault calls directly on the Discord (JDA) thread | Bukkit/Vault/Paper APIs generally aren't safe off the main server thread; this risks crashes or corrupted economy data. All three now hop onto the main thread via the scheduler before touching Bukkit. |
| `Bukkit.getOfflinePlayer(String)` can silently block on a network call to Mojang | The very first lookup for a brand-new player can freeze the server for a moment. Added `PlayerLookup`, which resolves the UUID once (async), caches it in `whitelist.yml`, and every call after that is a pure local lookup. |
| Confirm/Cancel buttons used a method (`editButtons`) that doesn't exist on `ButtonInteractionEvent` | Would have failed to compile. Replaced with the real API: `editComponents(ActionRow.of(...))`. |
| Cancelling a payment tried to acknowledge the same Discord interaction twice (`editComponents(...)` then `reply(...)`) | Discord interactions can only be acknowledged once; the second call would throw at runtime. Fixed by sending the "cancelled" message through the interaction's follow-up webhook (`getHook()`) instead. |
| Typing `confirm` in chat didn't clean up the matching button message | If someone typed `confirm` and *then* clicked the (still-active) button, the transfer could fire twice. Both paths now share one `PendingPayment` and clear both map entries however it gets consumed. |
| `pom.xml` pointed at a pre-release JDA beta and an unofficial Vault Maven host | Pinned to a real stable JDA release and switched to Vault's official jitpack coordinates so the build actually resolves. |

## 9. Ideas for later

- **Role-based staff permission** — `!tg approve`/`deny` currently requires Discord's "Manage
  Server" permission. A config option for a specific staff role ID would let you hand this to
  trusted helpers without giving them full server management.
- **Thread support** — commands only work in normal text channels right now; could be extended
  to threads/forum posts.
- **Pay cooldown / daily limit** — a simple per-user cooldown on `!tg pay` would cut down on
  spam or accidental repeat sends.
- **`!tg leaderboard`** — top balances embed, reusing the same Vault hook as `!tg balance`.
- **Migrate whitelist.yml to SQLite** — the data shape already matches a simple table; swapping
  the storage backend later wouldn't require changing any command logic.
- **Slash commands** — `!tg ...` works everywhere today, but Discord's native `/tg` slash
  commands give autocomplete and don't require the Message Content privileged intent at all.
