# TFM Admin Panel

Client-side Fabric administration overlay, macro dock, smart lookup pipeline, and chat utilities for **TotalFreedom** on **Minecraft 26.3**.

## Features

- **Draggable Chat Dock (`T` to open chat):**
  - Whole-window UI scaling (`65%`, `75%`, `85%`, `100%`) + bottom-right corner resize + 26×26 draggable Mace compact square.
  - 7 tabs: **Macros**, **Punish**, **Spy**, **All Commands** (rank-filtered & searchable), **PH** (Punishment History viewer), **Rules** (TotalFreedom Conduct Policy reasons), and **Intel** (captured IPs, UUIDs, CommandSpy commands, and coordinates).
  - Toggleable **Fill** (prefill chat without auto-send) vs **AutoSend** mode.
  - Live resolved command tooltips on every button.
- **ChatPatches Right-Click Integration:**
  - **`Copy / Utils`** (Aqua): 1-click Copy IP (supports multi-IP `/ips` outputs), Copy `/24` & `/16` ranges, Copy UUID, Copy User, Copy Command / Fill Command, Copy Coords / TP, Copy URL, and Copy Clean Line (strips `§` codes, ChatHeads glyphs, and `(xN)` counters).
  - **`TFM: <target>`** (Gold):
    - **`Smart PH (User+IPs)`**: runs `/ph <user> 1`, resolves **all** IPs via `/ips` (if online) or `/seen` (if offline, with auto-fallback), and runs `/ph <ip> 1` on each IP.
    - **`Smart Alts (User+IPs)`**: runs `/alts <user>` + `/alts <ip>` on every resolved IP.
    - **`Smart /seen <IPs>`**: resolves all IPs and runs `/seen <ip>` on each.
  - **`Danger: <target>`** (Red, safe default click): instant `/gtfo -s` (24h silent ban + rollback), `/tban -rb 24h`, `/tban -rb` (5m grief), `/smite`, and safe-prefill `/banip <r24>` for bot raids.
- **Clickable `[TP]` on Coordinate Alerts:**
  - Automatically appends clickable green **`[TP]`** (and aqua **`[TP:<world>]`**) to server messages with coordinates (e.g. `[EntitySizeGuard] ... CAT@flatlands:-73706,64,-455963`, CoreProtect headers).
- **Integrated Eagler Bot Detector:**
  - Prepends red **`[BOT] `** to Tab list entries and above-head nametags + sends clickable `[ CLICK TO BAN ]` alerts.
  - Toggleable in the **Spy** tab or via `/eaglerbot toggle` and `/eaglerbot autoban`.
- **Readable Ban Timestamps:**
  - Rewrites TotalFreedom's raw UTC ban/history timestamps into human-readable durations (`for 1d 2h`, `3h 12m ago`) with the exact timestamp preserved on hover.

## Building

Requires **Java 25**.

```bash
./gradlew build
```

Output jar: `build/libs/tfmadminpanel-1.0.0+26.3.jar`
