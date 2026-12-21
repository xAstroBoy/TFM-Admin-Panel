# TFM Admin Panel

Client-side **Fabric, NeoForge & Forge** administration overlay, smart lookup pipeline, and chat utilities for **TotalFreedom** on **Minecraft 26.3 & 26.4**.

> **ChatPatches is optional** — `TFM Admin Panel` works standalone and does not replace ChatPatches. When ChatPatches is installed, right-click submenus are automatically added to its context menu.

## Features

- **ChatPatches Right-Click Integration (optional):**
  - **`Copy / Utils`** (Aqua): 1-click Copy IP (supports multi-IP `/ips` outputs), **`IP Lookup (ISP/Org/VPN)`**, **`Open IPLocation.net`**, Copy `/24` & `/16` ranges, Copy UUID, Copy User (resolves real username behind `/nick`), Copy/Fill Command, Copy/TP Coords, Copy URL, and Copy Clean Line.
  - **`TFM: <target>`** (Gold):
    - **`Check Creative Kill (/whois)`**: runs `/whois <player>` and flags Creative/God-mode killing with prefill-only punish buttons (automatically targets the killer on PvP kill messages).
    - **`Smart PH (User+IPs)`**: runs `/ph <user> 1`, resolves all IPs via `/ips` (online) or `/seen` (offline), and runs `/ph <ip> 1` on each IP.
    - **`Smart Alts (User+IPs)`** & **`Smart /seen <IPs>`**.
    - **`IP Lookup (ISP/Org/VPN)`**: async factual lookup via `ip-api.com` + `proxycheck.io` (Location, ISP, Org, ASN, VPN/Proxy/Hosting/Mobile flags, Risk score, plus `[IPLocation]`, `[IPInfo]`, `[Scamalytics]`, `[AbuseIPDB]` links).
    - **`TP (/tpo)`**, **`InvSee (/openinv)`**, **`EnderSee (/openender)`**.
  - **`Noob: <target>`** (Gold, prefill-only): compact duration dropdown (`5m`, `30m`, `1h`, `6h`, `24h`) that pastes `/noob -rb <player> <time> ` into chat without auto-sending or auto-filling a reason.
  - **`Danger: <target>`** (Red, prefill-only): `/gtfo -s`, `/noob -rb`, `/smite`, `/banname`, `/unban`, `/unban -r`, and `/banip <r24>` — always pastes into chat, never auto-sends.
- **Sign & Book Spy Extractor Drawer:**
  - Hides SignSpy & BookSpy from main chat by default (`Hide:ON/OFF` toggle) into a compact draggable `Sign/Book` pill in the Chat screen, while preserving server `[View]` / `[Read]` actions and hover previews.
  - Thumbtack button in the `Sign/Book` header pins it to the HUD so it stays on screen after chat is closed (display only; open chat to interact).
  - Collapses rapid consecutive edits, filters by `All` / `Signs` / `Books` / `Flagged`, and flags potential red-flag patterns (`AGE/GROOM`, `E-DATE`, `PII/LOC`, `OFF-SITE`, `NSFW`, `LINK`, `IP`, and behavioral `Sign-Chat`).
- **Creative Kill Check (`[Check CK]`):**
  - Appends clickable `[Check CK]` (`/whois <killer>`) to PvP kill messages and prints a verdict banner with prefill-only buttons.
- **Clickable `[TP]` on Coordinate Alerts:**
  - Appends clickable `[TP]` (and `[TP:<world>]`) to server coordinate alerts (e.g. `[EntitySizeGuard]`, CoreProtect headers).
- **Integrated Eagler Bot Detector:**
  - Prepends red **`[BOT] `** to Tab list entries and above-head nametags + sends clickable alerts.
  - Toggleable in the **Spy** tab or via `/eaglerbot toggle` and `/eaglerbot autoban` (`autoban` is OFF by default).
- **Draggable Chat Macro Dock & Full Admin Panel (`P`):**
  - Floating chat dock is **OFF by default** (can be enabled anytime from the `P` panel).
  - Whole-window UI scaling (`65%–100%`), corner resize, and 7 tabs (**Macros**, **Punish**, **Spy**, **All Commands**, **PH**, **Rules**, **Intel**).
- **Readable Ban Timestamps:**
  - Rewrites raw UTC ban/history timestamps into human-readable durations (`for 1d 2h`, `3h 12m ago`) with the exact UTC timestamp preserved on hover.

## Credits

- **Eagler Bot Detector** — original **Eagler Bots** (`eagler-bot-tags`) detection logic & mixin design by **Sceptor**.
- **ChatPatches** — optional right-click context menu integration targets [ChatPatches](https://github.com/mrbuilder1961/ChatPatches) by **obro1961**.

## Building

Requires **Java 25**.

```bash
# Fabric 26.3 / 26.4
./gradlew build
./gradlew build -Pminecraft_version=26.4 -Pminecraft_dep=~26.4 -Pfabric_api_version=0.169.4+26.4 -Pversion=1.0.0+26.4

# NeoForge 26.3 / 26.4
./gradlew -p neoforge jar -Pmc_version=26.3 -Pneoforge_version=26.3.0.119
./gradlew -p neoforge jar -Pmc_version=26.4 -Pneoforge_version=26.4.0.34-beta

# Forge 26.3 / 26.4
./gradlew -p forge jar -Pmc_version=26.3 -Pforge_version=26.3-66.1.13
./gradlew -p forge jar -Pmc_version=26.4 -Pforge_version=26.4-67.0.8
```
