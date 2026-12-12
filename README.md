# ☀️ SolarReports

A global player reporting system for **Paper** and **BungeeCord / Velocity** networks, featuring clean staff GUIs, native non-premium player head textures via **SkinsRestorer v15**, multi-language support (**ES / EN / PT / FR**), asynchronous persistence (**SQLite / MySQL** with **HikariCP**), and dual **Discord** integration (**Webhook** or **Interactive JDA 5 Bot**).

---

## 📋 Table of Contents

- [Key Features](#-key-features)
- [Requirements & Dependencies](#-requirements--dependencies)
- [Building & Installation](#-building--installation)
- [Commands & Usage](#-commands--usage)
- [Permissions](#-permissions)
- [Staff GUIs](#-staff-guis)
- [Priorities, Escalation & Offense Classification](#-priorities-escalation--offense-classification)
- [Cross-Server Sync (BungeeCord / Velocity)](#-cross-server-sync-bungeecord--velocity)
- [Discord Integration](#-discord-integration)
- [Skin Support (SkinsRestorer v15)](#-skin-support-skinsrestorer-v15)
- [Multi-Language System (i18n)](#-multi-language-system-i18n)
- [Database](#-database)
- [Configuration (`config.yml`)](#-configuration-configyml)
- [Project Architecture](#-project-architecture)

---

## ✨ Key Features

- **Complete Staff GUI Suite (5 menus):**
  - **Dual-View Main Queue:** toggle with one click between **Players View (Heads)** (grouped by reported player) and **All Reports View (Books)** (individual reports).
  - **User Management:** player summary, complete report history as books, local/cross-server teleportation, quick latest-report inspection, and bulk resolution (*Resolve All*).
  - **Report Detail:** claim/handle, change status (`OPEN`, `WAITING`, `IN_PROGRESS`, `DONE`, `ARCHIVED`), cycle priority, teleport to reported player, add/read internal staff comments, and delete.
  - **Close With Reason Menu:** preset outcomes (*Verified / Struck Out*, *False Report*, *Insufficient Evidence*) or a custom reason entered via chat.
- **Advanced Sorting & Filtering:**
  - Sort by **Newest**, **Oldest**, **Priority**, or **Most Reports (24h)**.
  - Filter by **Offense Category** (`CHEATING`, `TOXICITY`, `SPAM`, `GRIEFING`, `SCAMMING`, `EXPLOITING`, `OTHER`).
  - Filter by **Queue / Status** (`ACTIVE QUEUE`, `OPEN`, `WAITING`, `IN_PROGRESS`, `DONE`, `ARCHIVED`, `ALL`).
- **Real-Time Interactive Alerts:**
  - Staff chat alerts with detailed hover tooltips and one-click inspection (`/report inspect <id>`).
  - Per-staff notification toggle (`/report toggle` or GUI button) persisted in the database.
  - Configurable sound effects for new reports, GUI clicks, status changes, and errors.
- **Priorities & Automatic Escalation:**
  - Automatic priority assignment based on reporter permissions (`solarreports.priority.*`).
  - Automatic escalation to `HIGH` or `URGENT` when a player crosses 24-hour report count thresholds.
- **Automatic Offense Classification:**
  - Classifies incoming report reasons automatically using configurable keyword lists in `config.yml`.
- **Anti-Abuse Protections:**
  - Configurable report cooldown.
  - Duplicate report protection against the same target within a configurable time window.
  - Configurable minimum and maximum reason length.
  - Optional self-report prevention and protection for players with `solarreports.bypass`.
  - Optional offline and cross-server player reporting (cached offline players or players online on other network servers).
- **Cross-Server Network Support (BungeeCord / Velocity):**
  - Automatic server name detection (`GetServer`).
  - Periodic global online player list synchronization (`PlayerList ALL`) for `/report` and `/report history` tab completion.
  - Real-time broadcast of new reports and status updates to staff across all servers.
  - Automatic cross-server staff teleportation to the reported player's server and location.
- **Discord Integration:**
  - **Webhook Mode:** lightweight rich embeds with zero bot setup.
  - **Interactive Bot Mode (JDA 5):** live-updated embeds with localized action buttons (*Set as Waiting*, *Set as In Progress*, *Close*, *Archive*, *Delete*) and optional staff role restriction.
- **Player Head Skins (Online & Non-Premium):**
  - Asynchronous **SkinsRestorer v15** support with Paper profile completion fallback and a 15-minute in-memory cache so GUIs open instantly with zero lag.
- **Native Multi-Language (ES, EN, PT, FR):**
  - Automatic Minecraft client locale detection.
  - One-click language switcher inside the GUI or via `/report lang <code>`.
  - Supports both legacy color codes (`&c&l`, `&#FF5555`) and **MiniMessage** (`<red><bold>`, `<gradient:...>`).
  - Leave any message blank (`""`) to silence it completely.
- **22 Granular Feature Toggles:**
  - Enable or disable nearly any plugin feature directly under `features:` in `config.yml`.

---

## 📦 Requirements & Dependencies

| Component | Version / Details |
| --- | --- |
| **Java** | Java 25 |
| **Server** | Paper `26.3` – `26.4` (compiled against Paper `26.4` API, minimum `api-version: 26.3`) |
| **Build Tool** | Apache Maven |
| **Proxy (Optional)** | BungeeCord or Velocity (with `bungee-plugin-message-channel` enabled) |
| **Skins (Optional)** | SkinsRestorer `15.12.6+` (`softdepend`) |

### Runtime Libraries (`plugin.yml`)

Paper automatically downloads and loads these dependencies at runtime, keeping the compiled JAR lightweight:

- `com.zaxxer:HikariCP:6.2.1`
- `org.xerial:sqlite-jdbc:3.47.2.0`
- `com.mysql:mysql-connector-j:9.1.0`
- `net.dv8tion:JDA:5.0.1`

---

## 🚀 Building & Installation

### Build from Source

```bash
git clone https://github.com/haroldrodass/SolarReports.git
cd SolarReports
mvn clean package
```

The compiled plugin JAR will be generated at `target/SolarReports-1.1.0.jar`.

### Server Setup

1. Drop `SolarReports-1.1.0.jar` into the `plugins/` directory of each Paper server.
2. Start the server once to generate `plugins/SolarReports/config.yml` and `plugins/SolarReports/messages/{es,en,pt,fr}.yml`.
3. Configure storage:
   - **Single server:** keep `storage.type: "SQLITE"` (default).
   - **BungeeCord / Velocity network:** set `storage.type: "MYSQL"` pointing to the same shared database on every server and keep `bungee.enabled: true`.
4. *(Optional)* Configure your Discord Webhook or Bot credentials in `config.yml`.
5. Apply changes with `/report reload` or by restarting the server.

---

## 💬 Commands & Usage

Main command: `/report` — Aliases: `/reports`, `/rep`

| Command | Description | Permission |
| --- | --- | --- |
| `/report <player> <reason>` | Submits a report against a player (local, on another network server, or cached offline). | `solarreports.report` |
| `/report` | Opens the staff Reports GUI; shows command usage to regular players. | `solarreports.staff` |
| `/report inspect <id>` | Opens the Report Detail GUI for report `#<id>` (also triggered by clicking chat alerts). | `solarreports.staff` |
| `/report history <player>` | Opens the User Management & Report History GUI for the specified player. | `solarreports.staff` |
| `/report toggle` | Toggles real-time report chat alerts on or off for the staff member. | `solarreports.toggle` |
| `/report lang <es\|en\|pt\|fr>` | Switches your personal UI and chat language (also accepts `/report language`). | *(None required)* |
| `/report reload` | Reloads `config.yml`, language files, date format, and the Discord service. | `solarreports.admin` |

### Tab Completion

- **1st argument:** suggests permitted subcommands (`toggle`, `history`, `reload`, `lang`), locally online players, and globally online BungeeCord players.
- **2nd argument:** suggests language codes (`es`, `en`, `pt`, `fr`) for `lang`, local/global players for `history`, or preset reasons (`reports.preset-reasons`) when reporting a player.

---

## 🔐 Permissions

| Permission | Description | Default |
| --- | --- | --- |
| `solarreports.report` | Allows players to submit reports. | `true` |
| `solarreports.staff` | Allows staff to open the Reports GUI, inspect reports, and view player history. | `op` |
| `solarreports.notify` | Allows staff to receive real-time new report and status update alerts. | `op` |
| `solarreports.toggle` | Allows staff to toggle their report notifications on or off. | `op` |
| `solarreports.manage` | Allows staff to claim reports, change status/priority, close reports, bulk-resolve, and add comments. | `op` |
| `solarreports.delete` | Allows staff to permanently delete reports. | `op` |
| `solarreports.teleport` | Allows staff to teleport to reported players (same server or cross-server). | `op` |
| `solarreports.bypass` | Bypasses cooldowns and duplicate checks; protects from being reported if `protect-bypass-players: true`. | `op` |
| `solarreports.admin` | Allows reloading configuration and reporting protected players. | `op` |
| `solarreports.priority.low` | Assigns `LOW` priority to reports submitted by this player. | `false` |
| `solarreports.priority.normal` | Assigns `NORMAL` priority to reports submitted by this player. | `false` |
| `solarreports.priority.high` | Assigns `HIGH` priority to reports submitted by this player (e.g., VIP / Media). | `false` |
| `solarreports.priority.urgent` | Assigns `URGENT` priority to reports submitted by this player. | `false` |
| `solarreports.*` | Grants all standard and administrative SolarReports permissions. | `op` |

---

## 🖥️ Staff GUIs

SolarReports provides 5 interactive menus with per-session view state persistence and pagination (36 items per page):

### 1. Main Report Queue (`54 slots`)

**Top Bar:**
- **Slot 0 (`Clock`):** Cycle sort mode (`Newest` → `Oldest` → `Priority` → `Most Reports 24h`).
- **Slot 1 (`Hopper`):** Filter by offense type (`ALL`, `CHEATING`, `TOXICITY`, `SPAM`, `GRIEFING`, `SCAMMING`, `EXPLOITING`, `OTHER`).
- **Slot 2 (`Spyglass`):** Filter by queue/status (`ACTIVE QUEUE`, `OPEN`, `WAITING`, `IN_PROGRESS`, `DONE`, `ARCHIVED`, `ALL`).
- **Slot 4 (`Nether Star`):** Global stats overview (Open, In Progress, Last 24h) and page refresh.
- **Slot 7 (`Globe Banner Pattern`):** One-click language switcher (`ES → EN → PT → FR`).
- **Slot 8 (`Lime / Gray Dye`):** Toggle staff chat notifications.

**Bottom Bar:**
- **Slots 45 / 53 (`Arrows`):** Previous / Next page.
- **Slot 49 (`Book / Player Head`):** Switch between **Players View (Heads)** and **All Reports View (Books)**.

**Click Actions:**
- In **Players View (Heads):**
  - *Left-Click:* open **User Management**.
  - *Right-Click:* open the player's **Report History (Books)**.
- In **All Reports View (Books):**
  - *Left-Click:* open **Report Detail**.
  - *Middle-Click:* advance to the next status (opens the Close Reason menu when transitioning to `DONE`).
  - *Right-Click:* delete report (`solarreports.delete`).

### 2. User Management (`45 slots`)
- **Slot 13:** Reported player's head showing 24h count, open/total reports, last server, and recent reasons.
- **Slot 20 (`Ender Pearl`):** Teleport directly or connect automatically via BungeeCord.
- **Slot 22 (`Book`):** View complete report history (open and closed reports as books).
- **Slot 24 (`Lime Concrete`):** *Resolve All* — marks all open/active reports for the player as `DONE`.
- **Slot 31 (`Writable Book`):** Quick inspect the player's latest report.
- **Slot 36 (`Arrow`):** Back to the main queue.

### 3. Player Report History as Books (`54 slots`)
- Displays up to 250 reports for a specific player ordered newest-first, with pagination and book quick-actions.

### 4. Report Detail (`45 slots`)
- **Slot 13:** Reported player's head with full report metadata.
- **Slot 19 (`Name Tag`):** Claim / Handle (sets you as handler and changes status to `IN_PROGRESS`).
- **Slot 20 (`Orange Dye`):** Set status to `WAITING`.
- **Slot 21 (`Yellow Dye`):** Set status to `IN_PROGRESS`.
- **Slot 22 (`Lime Dye`):** Close report (opens the Close Reason menu if `close-reasons: true`).
- **Slot 23 (`Chest`):** Set status to `ARCHIVED`.
- **Slot 24 (`Ender Pearl`):** Teleport / connect to reported player.
- **Slot 25 (`Barrier`):** Permanently delete report.
- **Slot 29 (`Blaze Powder`):** Cycle report priority (`LOW → NORMAL → HIGH → URGENT`).
- **Slot 31 (`Feather`):** Add an internal staff comment via chat prompt (type `cancel` to abort; max 400 characters).
- **Slot 33 (`Written Book`):** View all internal staff comments in chronological order.

### 5. Close With Reason Menu (`27 slots`)
- **Slot 10:** `Verified / Struck Out`
- **Slot 12:** `False Report`
- **Slot 14:** `Insufficient Evidence`
- **Slot 16:** `Custom Reason` (prompts in chat; type `cancel` to abort; max 200 characters).

---

## 🎯 Priorities, Escalation & Offense Classification

### Priority Levels
- `LOW` (weight 1)
- `NORMAL` (weight 2)
- `HIGH` (weight 3)
- `URGENT` (weight 4)

When a report is created, its final priority is the maximum of:
1. The reporter's permission-based priority (`solarreports.priority.urgent`, `.high`, `.low`, `.normal`) or `reports.priority.default`.
2. The auto-escalated priority based on how many times the target was reported in the last 24 hours (`high-threshold: 3`, `urgent-threshold: 5`).

### Offense Classification
Each report reason is matched case-insensitively against the keyword lists under `reports.offense-categories`:
- `CHEATING`, `TOXICITY`, `SPAM`, `GRIEFING`, `SCAMMING`, `EXPLOITING`, with fallback to `OTHER`.

---

## 🌐 Cross-Server Sync (BungeeCord / Velocity)

`BungeeBridge` communicates over the standard `BungeeCord` plugin messaging channel using the `SolarReports` subchannel:

- **`GetServer`:** auto-detects the current backend server name (overriding the `server-name` fallback).
- **`PlayerList ALL`:** refreshes the global online player list every 10 seconds (`200 ticks`).
- **`Forward` → `NEW_REPORT`:** broadcasts new report notifications to staff across all servers.
- **`Forward` → `STATUS_UPDATE`:** synchronizes status update notifications across the network.
- **`Forward` → `PENDING_TP` + `Connect`:** switches the staff member to the target server and automatically teleports them to the reported player upon arrival (expires after 20 seconds if the staff member does not arrive).

---

## 🤖 Discord Integration

Configured under `discord:` in `config.yml`, with its own independent language setting (`discord.language`):

1. **Webhook Mode (`discord.webhook.enabled: true`):**
   - Sends rich embeds asynchronously using `java.net.http.HttpClient`.
   - Includes the reported player's avatar (`mc-heads.net`), status color, reporter, reported player, server, priority, offense category, 24h count, status, and reason.
2. **Interactive Bot Mode with JDA 5 (`discord.bot.enabled: true`):**
   - Posts embeds and stores `discord_message_id` in the database.
   - Automatically edits the Discord embed whenever status, priority, comments, or close reason changes in-game, and deletes the Discord message when a report is deleted.
   - Optional localized action buttons (`buttons-enabled: true`): **Set as Waiting**, **Set as In Progress**, **Close (Verified)**, **Archive**, and **Delete**.
   - Optional role check (`staff-role-id`) to restrict button interactions to staff members.
   - Actions triggered from Discord notify online Minecraft staff and broadcast via BungeeCord.

---

## 🧑‍🎨 Skin Support (SkinsRestorer v15)

`SkinService` resolves player head textures without blocking the main server thread:

1. **Online Fast Path:** copies the active `PlayerProfile` directly from online players (including textures already applied by SkinsRestorer).
2. **In-Memory Cache:** caches resolved textures for **15 minutes**.
3. **Async Resolution:**
   - When **SkinsRestorer v15** is installed and `features.skinsrestorer: true`, queries `getPlayerStorage().getSkinForPlayer(...)`, `getSkinOfPlayer(...)`, and `getSkinStorage().findSkinData(...)`.
   - Falls back to Paper's `PlayerProfile#complete(true)` for premium accounts.
   - Updates the GUI slot live on the main thread as soon as the texture finishes loading.

---

## 🌍 Multi-Language System (i18n)

Bundled language files in `src/main/resources/messages/`:
- `es.yml` — Spanish (default)
- `en.yml` — English
- `pt.yml` — Portuguese
- `fr.yml` — French

**Language resolution order:**
1. Player's saved manual language preference (if `features.language-selector: true`).
2. Player's Minecraft client locale (if `language.auto-detect-client: true` and supported).
3. Server default configured in `language.default`.

**Text formatting:**
- Automatically converts legacy color/format codes (`&0`-`&f`, `&k`-`&r`, `&#RRGGBB`) into **MiniMessage** tags, allowing both syntaxes to be mixed seamlessly.
- Setting any message string to `""` disables sending that message.

---

## 🗄️ Database

Managed by `StorageManager` with **HikariCP** and a dedicated 4-thread executor (`SolarReports-DB`) returning `CompletableFuture`.

### Supported Engines
- **SQLite** (`reports.db`, ideal for standalone servers).
- **MySQL** (recommended for BungeeCord / Velocity networks, with configurable pool size and prepared statement caching).

### Schema & Automatic Migrations

1. **`sr_reports`:** stores `id`, `reporter_uuid`, `reporter_name`, `reported_uuid`, `reported_name`, `reason`, `offense_type`, `priority`, `server_name`, `status`, `handler_uuid`, `handler_name`, `close_reason`, `closed_at`, `created_at`, `updated_at`, and `discord_message_id`.
2. **`sr_comments`:** stores internal staff notes (`id`, `report_id`, `author_uuid`, `author_name`, `content`, `created_at`).
3. **`sr_staff_prefs`:** stores per-UUID staff preferences (`uuid`, `notifications_enabled`, `language`).

Indexes (`idx_sr_reported_created`, `idx_sr_status`, `idx_sr_offense`, `idx_sr_comments_report`) and safe column migrations for existing databases are applied automatically on startup.

---

## ⚙️ Configuration (`config.yml`)

### Feature Toggles (`features.*`)

| Key | Default | Description |
| --- | --- | --- |
| `staff-gui` | `true` | Allows staff to open the Reports GUI with `/report`. |
| `default-view` | `"HEADS"` | Initial queue view mode (`HEADS` or `BOOKS`). |
| `view-mode-toggle` | `true` | Shows the Heads ↔ Books view toggle button. |
| `sorting` | `true` | Enables the queue sorting button. |
| `offense-filter` | `true` | Enables filtering by offense category. |
| `status-filter` | `true` | Enables filtering by queue/status. |
| `stats-refresh-button` | `true` | Displays the Global Overview & Refresh button. |
| `language-selector` | `true` | Shows the one-click language button and enables `/report lang`. |
| `notification-toggle` | `true` | Enables `/report toggle` and the GUI notification button. |
| `chat-alerts` | `true` | Sends chat alerts to online staff on new reports. |
| `clickable-chat-alerts` | `true` | Makes chat alerts interactive with hover tooltip and click-to-inspect. |
| `notify-status-updates` | `true` | Notifies online staff in chat when a report status changes. |
| `priorities` | `true` | Enables priorities, 24h auto-escalation, and the priority selector. |
| `close-reasons` | `true` | Enables the Close With Reason menu. |
| `comments` | `true` | Enables internal staff comments on reports. |
| `teleport` | `true` | Enables local and cross-server teleport buttons in GUIs. |
| `bulk-resolve` | `true` | Enables the *Resolve All* button in User Management. |
| `allow-offline-reports` | `true` | Allows reporting cached offline players or players on other Bungee servers. |
| `skinsrestorer` | `true` | Uses SkinsRestorer v15 for non-premium head textures. |
| `cooldown` | `true` | Enables report cooldowns for non-bypass players. |
| `duplicate-protection` | `true` | Prevents duplicate reports against the same target within the configured window. |
| `preset-reasons-tab` | `true` | Suggests preset reasons in `/report <player> <tab>`. |

### Other Configuration Sections
- `server-name` & `date-format`: fallback server name and timestamp format (`dd.MM.yyyy HH:mm:ss`).
- `language`: default language and client locale auto-detection.
- `storage`: engine selection (`SQLITE` / `MYSQL`), credentials, SSL, and pool size.
- `bungee`: toggle cross-server plugin messaging.
- `reports`: cooldowns, duplicate window, self-report toggle, bypass protection, reason length bounds, priority defaults/permissions, 24h escalation thresholds, offense keyword categories, and preset tab reasons.
- `sounds`: enable/disable sounds and customize sound keys (`new-report`, `gui-click`, `status-change`, `error`).
- `discord`: embed language, Webhook configuration, and JDA Bot settings.

---

## 🏗️ Project Architecture

```text
SolarReports/
├── pom.xml
└── src/main/
    ├── java/dev/eychro/solarReports/
    │   ├── SolarReports.java               # Main plugin class, lifecycle, alerts, and preference cache
    │   ├── bungee/
    │   │   └── BungeeBridge.java           # BungeeCord/Velocity messaging & cross-server teleportation
    │   ├── command/
    │   │   └── ReportCommand.java          # /report command, subcommands, validation, and tab-complete
    │   ├── discord/
    │   │   └── DiscordService.java         # Dual integration: HTTP Webhook & interactive JDA 5 Bot
    │   ├── gui/
    │   │   ├── GuiManager.java             # All 5 staff GUIs, inventory listeners, and chat prompts
    │   │   └── SolarGui.java               # InventoryHolder wrapper and item builder utilities
    │   ├── i18n/
    │   │   └── LanguageManager.java        # Bundle loader, Legacy -> MiniMessage converter, and helpers
    │   ├── model/
    │   │   ├── GlobalStats.java            # Global counters (open, in progress, last 24h)
    │   │   ├── OffenseType.java            # Offense categories and keyword classifier
    │   │   ├── QueueFilter.java            # Queue/status filter enum
    │   │   ├── Report.java                 # Core report record
    │   │   ├── ReportComment.java          # Internal staff comment record
    │   │   ├── ReportPriority.java         # Priority levels and 24h escalation logic
    │   │   ├── ReportStatus.java           # Report lifecycle states and Discord embed colors
    │   │   ├── ReportedPlayerSummary.java  # Aggregated per-player report summary
    │   │   ├── SortMode.java               # Queue sorting modes
    │   │   └── StaffPreferences.java       # Per-staff language and notification preferences
    │   ├── skin/
    │   │   └── SkinService.java            # Async head texture resolver with SkinsRestorer v15 & cache
    │   └── storage/
    │       └── StorageManager.java         # Async SQLite/MySQL persistence via HikariCP
    └── resources/
        ├── plugin.yml                      # Plugin metadata, commands, permissions, and runtime libraries
        ├── config.yml                      # General configuration and feature toggles
        └── messages/
            ├── es.yml                      # Spanish translation
            ├── en.yml                      # English translation
            ├── pt.yml                      # Portuguese translation
            └── fr.yml                      # French translation
```

---

## 👤 Author

- **eychro**
