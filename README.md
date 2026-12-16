# Nico's Super Mods (NSM)

A [Fabric](https://fabricmc.net/) mod for **Minecraft** focused on quality-of-life tools for **Hypixel SkyBlock**.

The goal of NSM is to fill niche gaps in Hypixel SkyBlock by providing high-quality, lightweight quality-of-life features that aren't available elsewhere.

## Features

### Dungeon tools
- **Room Stacking Detector**
- **Room Secret Timer**

### Hypixel Wiki browser

NSM contains an in-game browser for the Hypixel SkyBlock Wiki, so you don't have to open up your external browser every single time.

The integrated browser does **not** use a traditional browser engine. It was built from the ground up with the only purpose being browsing the Wiki, keeping resource usage as low as possible and preventing unnecessary RAM bloating.

Useful controls:

| Control                          | Action |
|----------------------------------|---|
| `Ctrl + [DEFAULT: Right Click]`  | Open the wiki of the selected item
| `Ctrl + L` / `Ctrl + K`          | Focus Wiki search |
| `Ctrl + T`                       | Open a new tab |
| `Ctrl + W`                       | Close the current tab |
| `Ctrl + Tab`                     | Next tab |
| `Ctrl + Shift + Tab`             | Previous tab |
| `Ctrl + F`                       | Find on page |
| `Enter` / `Shift + Enter`        | Next / previous find result |
| `Ctrl + D`                       | Toggle bookmark |
| `Ctrl + R`                       | Reload |
| `Alt + Left` / `Alt + Right`     | Back / forward |
| `Ctrl + Click` / middle-click    | Open an internal link in a new tab |
| Right-click                      | Open the link context menu |

#### Wiki content and attribution

The wiki browser fetches content from the [Independent Hypixel Skyblock Wiki](https://hypixelskyblock.minecraft.wiki/) at runtime.

Wiki text is provided under [CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/) and may be reformatted for display inside Minecraft. Images and other media may have separate licensing or attribution requirements; their original metadata and source information are shown where available.

NSM is not affiliated with or endorsed by Hypixel, the Independent Hypixel Skyblock Wiki, Weird Gloop, MediaWiki, or the Wikimedia Foundation.

The Wiki browser requires an internet connection (duh) and makes requests directly to the Hypixel Skyblock Wiki.

### Minion tools

NSM includes minion output and ROI tools backed by the public Hypixel Skyblock Bazaar API.

### Guild recruit finder

Run `/nsm recruit` to snapshot player names and displayed SkyBlock levels from the current lobby's tab list.
Results appear in local chat: one short start notice and one colored summary, showing at most five names.
Hover a name for player statistics or the match count for scan details.
Use `/nsm recruit results <page>` to see more matches without fetching profiles again.
The recruiter never sends chat, executes server commands, or invites players.
Scans run in the background, can be cancelled with `/nsm recruit cancel`, and stop when you leave the world.

Level-only scans use the visible `[level]` text beside each player, including scoreboard team formatting when no custom tab name is supplied.
Players below your minimum are skipped before any API requests. When all needed levels are visible, level-only scans make no HTTP requests and need no key.
An API key is required for MP, Catacombs, Slayer, profile mode/Ironman, guild checks, or an API fallback when a required level is missing from the display.
If a needed API key is not saved, the scan explains how to obtain one from the [Hypixel developer dashboard](https://developer.hypixel.net/).
Copy the key, then run `/nsm recruit key` to import it from your clipboard. Do not paste it into chat.
The key is stored as plain text in `config/nicos_super_mods/hypixel-api-key.txt`, separately from other settings.
It is sent only to Hypixel over HTTPS. `/nsm recruit clearkey` deletes it.

Set minimums with `/nsm recruit filter <filter> <minimum>`:

| Filter | Example | Meaning |
|---|---|---|
| `level` | `/nsm recruit filter level 100` | SkyBlock level |
| `mp` | `/nsm recruit filter mp 500` | Highest recorded Magical Power |
| `catacombs` | `/nsm recruit filter catacombs 30` | Catacombs level, capped at 50 |
| `slayer` | `/nsm recruit filter slayer 1m` | Total Slayer XP |

Numbers accept `k`, `m`, and `b`, including `1.5b`. Set a minimum to `0` to disable it.
Use `/nsm recruit filter guildless true` to require no existing guild, or `false` to skip guild checks.
Use `/nsm recruit filter mode normal` to select a profile mode (`any`, `normal`, `ironman`, `bingo`, or `island` for Stranded).
Use `/nsm recruit filter ironman only` for Ironman recruits, `exclude` to hide Ironman profiles, or `any` to allow every mode.
This changes the same profile-mode filter; all numeric minimums and the guildless setting stay in place.
Filters combine, persist between launches, and apply to the next scan.
`/nsm recruit filters` shows them; `/nsm recruit reset` clears them; `/nsm recruit help` lists commands.

Each scan reads fresh tab-list data and fetches only the profiles needed by enabled filters; guild-only checks skip profile requests.
When a profile is needed, its statistics come from the selected profile; when the API does not identify a selected profile,
the most recently saved profile is used. Visible levels take priority over API levels. Missing or private data cannot pass an enabled filter that requires it.
The scan reports missing data and lookup failures, paces requests using Hypixel's rate-limit headers, and stops on authentication errors or throttling.
Tab-list headers and synthetic NPC entries are ignored; custom player rows are resolved through Mojang's public name service when needed.

### Lag Monitor

An accurate TPS, Ping and Jitter display which also let's you differentiate between TPS issues, high ping, and a broken connection.

### Central HUD editor

HUD elements share one central layout system.

Open it with:

```text
/nsm gui
```

HUD positions and scales are saved automatically.

## Requirements

- **Minecraft:** 26.3 on the current development branch. Build from `version/26.2` for Minecraft 26.2.
- **Mod loader:** Fabric Loader 0.20.1 or later for the 26.3 build
- **Required mods:** Fabric API, Fabric Language Kotlin, ModMenu
- **Java:** 25 or later to run the mod. Use JDK 25 to build it.

See the [Minecraft 26.3 port notes](docs/minecraft-26.3-port.md) for the dependency changes and verification steps.

## Configuration

NSM uses SoftConfig, a MoulConfig fork, for its main user-facing settings.

### Generated data

Depending on which features are used, NSM may create files under the Minecraft `config` directory.

The config location is:

```text
%APPDATA%/.minecraft/config/nicos_super_mods
```

## Acknowledgements

Some ideas and implementation details were inspired by existing Hypixel SkyBlock mods and the work of their developers.

## Network access

NSM is client-side, but some features communicate over the network:

- The Wiki browser requests public Wiki and MediaWiki data.
- Bazaar tools request public Hypixel/Bazaar data through the project's API service.
- The recruit finder requests profiles or guild membership from Hypixel only when the enabled filters need them,
  and resolves custom tab-row names through Mojang when an API lookup needs their UUID. API keys are never sent to Mojang.
- Remote Wiki images are downloaded asynchronously.
- The lag monitor sends lightweight ping requests over the active Minecraft connection while monitoring a run.

## Notes
The license of this repository applies to NSM's source code only and does not grant additional rights to third-party wiki content, images, or other assets.
