# TFM Admin Panel

Client-side **Fabric, NeoForge & Forge** administration overlay, smart lookup pipeline, and chat utilities for **TotalFreedom** on **Minecraft 26.3, 26.4 & 26.4.1**.

> **ChatPatches is optional** — `TFM Admin Panel` works standalone and does not replace ChatPatches. When ChatPatches is installed, right-click submenus are automatically added to its context menu.

## Features

- **ChatPatches Right-Click Integration (optional):**
  - Look-ups, teleports and copies run on a click. Anything that changes a player goes into chat on a click and runs with `Shift` + click; the hover shows the exact command. Rows that don't fit the line are left out.
  - **`Copy`**: also the clean text, IPs, coordinates and the line as `/tellraw`.
  - **`<player>`**: `History` (`/ph` on the name and each IP), `Alts`, `/whois`, `/seen`, `/findip`, `/baninfo`, reports, and `IP info` via `ip-api.com` + `proxycheck.io` (location, provider, VPN/proxy flags, risk score). On a kill line also `Kill check` for creative or god mode.
  - **`Go to`**: teleport, bring here, spectate, inventory, ender chest, an offline player's last place, and coordinates on the line.
  - **`Warn`** and **`Smite`**: your own words or a usual reason. `Smite 2/3` is today's count.
  - **`Mute & hold`**: mute, shush, block commands, freeze, cage, lock up and strikes, with their undos.
  - **`Ban`**: `/noob`, kick, `/gtfo`, IP and name bans, `Undo my last ban` and unbans.
  - **`Coins`**: wallet and bank accounts, `Confiscate all`, share their coins with everyone, and what Senior Admins can do with `/economy`: take a part, give or lend from the bank.
  - **`More`**: CoreProtect look-up, rollback and restore for that player, title, premium check, reports, deop and others.
  - **`Confiscate 38`** and **`Share 38`**, first on the line of a chat reaction's winner. One click and they pay what they won to you, or to everyone online with one `/wildcard`; what can't be split goes to you. If they've spent some, it's what's left. No question, and only once per win.
  - Join and leave lines have `Ban name` near the top, command spy lines `Command`, and Sign Spy lines the server's own buttons.
- **Coins & Economy (`Coins` tab):** every `/economy` and `/bank` command, and `Confiscate All`. That takes, at once and without a question, wallet, checking and savings into the server's bank, and checks that nothing is left. Coins a player donated to the bank pay their tax first, so it may take more than one try, and it tells you. Without the Senior Admin rank it can only take the wallet, which goes to you, with a button to share those coins with everyone but the one they were taken from, and one to give them back if it was a mistake. `Share My Coins` asks how many of your own coins to split between everyone online, and shows what each player gets. The server can't touch the accounts of players who are offline, so those go on a waiting list and you get a `[Confiscate]` button once they're back online.
- **Bad names:** join and leave messages of players with an inappropriate name get a `[Ban Name]` button. Red is a sure one and bans on a click, yellow only fills chat. Shortly after you join, red names already online are listed once.
- **Chat translator (`Translate Chat` in the `Extras` tab):** puts chat, private messages and staff chat into your game's language, for you only.
  - `BUTTON` (default): lines in another language get `[Translate]`. `AUTOMATIC`: the translation shows below them. `OFF`: neither. `Translate` in the right-click menu works for any line somebody wrote.
  - Uses the free `mymemory.translated.net`, which needs no key but only takes about 5000 letters a day. The text is sent without its writer, the names of players online and contacts. With `BUTTON` that's only what you click, with `AUTOMATIC` every line in another language, private messages from command spy too.
- **Command Spy box (`Extras` tab, optional):** shows what `/cmdspy` prints in a box of its own beside chat.
- **Sign & Book Spy Extractor Drawer:**
  - Click an entry to open it at any distance, also after the server's own button ran out. `Edit sign` takes you to the sign and opens it, and warnings about e-dating can be put on it.
  - `SOCIAL` marks a contact that was shared (Discord, Snapchat, phone number and so on), `SOCIAL?` one that was asked for.
  - `Translate` puts a sign or book into your game's language. Only when you click it, and only the text without its writer's name and contacts is sent, to `mymemory.translated.net`.
  - Collects SignSpy & BookSpy messages in a compact draggable `Sign/Book` pill in the Chat screen, while preserving server `[View]` / `[Read]` actions and hover previews. With `Hide:ON`, they stay out of main chat, but only while the panel is open on screen.
  - Every sign and book is saved to `config/tfmadminpanel/signspy/<date>.log`, and hidden ones still go to the game's log. `Copy all` copies the whole tab.
  - Thumbtack button in the `Sign/Book` header pins it to the HUD so it stays on screen after chat is closed (display only; open chat to interact).
  - Collapses rapid consecutive edits, filters by `All` / `Signs` / `Books` / `Flagged`, and flags `NSFW`, `THREAT`, `LINK` and `IP`.
  - **Grooming detection** follows whole sign conversations instead of single words: who asks whom for their age, home, socials, photos or secrecy, and whether the other player said they're a minor. Flags are `GROOM?`, `GROOM!`, `MINOR+GROOM` (a minor just gave their age to a suspect), `PROBING`, `PII-LEAK`, `INTIMATE`, `SECRECY`, `CONTACT` and `E-DATE` (flirting such as "hi beautiful" too, at any age). Hover a flagged row to see what led to it. A flag is a reason to look, not proof.
  - **Someone who may need help, or a closer look:** `SELF-HARM`, `EMERGENCY` (911, someone hurt), `SAD` (sad or bullied), `UPSET` (refuses something or wants to be left alone), `HELP?`, `CREEP` (calls someone one), `HATE` (against a people, faith or country), `AGE 7` (says they're under 13), `STAFF?` (says they're staff, without a rank) and `NAME` (inappropriate name, once per player). Books are checked again on every page once the server sent all of it.
- **Knockback Guard (`Extras` tab, off by default):**
  - `EXPEL` stops `/expel` and the clownfish from pushing you, ending your flight or blasting their sounds. `ALL` stops every push, including jumppads, `/orbit` and the grappling hook. Only works on tfreedom.org.
- **Crash + Rotate Guard (`Extras` tab, off by default):**
  - `/crash` can't freeze or crash your game: huge particle packets, endlessly repeating text, floods of empty maps and fake worlds are dropped. The fake worlds method also makes the server teleport you and kick you after two minutes, which only rejoining ends.
  - `/rotate` can't turn your view on tfreedom.org.
- **Item Binds (`Extras` tab, or a key set in Controls):**
  - Makes the held item run actions when you hit or use it on a player, mob or block, place or break a block, or click in the air. Actions run top to bottom: `/command`, `chat: text`, `wait 1s`, `@copy text`, `@smartph`, `@smartalts`, `@iplookup`, `@ck` and `@pickpocket 10 {player}` (any number, or `all`).
  - Variables such as `{player}`, `{uuid}`, `{block}`, `{bx}`, `{nearest}` and `{clip}` are one click to insert. The `Text` view shows all binds as text to edit or share.
  - Each bind either runs, or with `Prefill chat` only types its command or `chat:` text into chat for you to finish.
  - Infinity Item Editor opens the same editor for the item you're working on, with `Bind Command`.
  - The `For` button picks where the binds are saved:
    - `this item (shareable)`, the default in creative mode: on the item, in its `custom_data`. Drop it, hand it over or put it in a chest, and it works for everyone with this mod.
    - `this item (only you)`: on your computer, for this item and copies of it. The item only gets a hidden id. Binds older versions saved for a name or type become these the first time you hold such an item in creative mode.
    - Items with this name, or every item of the type: on your computer (`config/tfmadminpanel/item_binds.json`). Only you can see and use these, and saving them works in survival.
  - An item bound by someone else first lists what it would run, with one click on `[Allow]`. The same binds are only asked about once.
  - Items bound with older versions (`tfm_tool` / `tfm_cmd` in `custom_data`) keep working without asking, whoever gave them to you, and lose their bind when dropped.
- **TF Admin Toolkit (creative tab, needs [Infinity Item Editor](https://github.com/xAstroBoy/Infinity-Item-Editor-Reborn)):**
  - Ready-made tools that run TotalFreedom commands when you hit or use them: bans, rollbacks, lookups, lag cleanup, chat and more, sorted by what they do, plus shulker boxes with kits for common situations (hidden until you turn on `Toolkit Kits` in the `Extras` tab). Anything that affects the whole server needs `Shift`.
  - `Pickpocket`: hit or right-click a player to take 1, 10, 25, 100 or all coins from their wallet into yours, without a question.
  - `Shift` + right-click with a ban tool undoes the last ban made with it, the way it was made: silently, with builds put back, or with the strike removed. Click again for the one before. `Undo Last Ban` does this for any ban you made since the game started, typed ones too.
  - Written signs with the server's rules, warnings about e-dating, tips against sharing private details, and signs for new players, griefed players, handy commands, name colors, coins, shops, building, redstone without lag, private builds, kind chat and common tricks, and for a PvP arena, spleef, hide and seek, parkour, parties, build contests and a roleplay city, one by one or as a whole wall that one click builds. In the admin world it asks for a second click. The `Wall Remover` takes such a wall down again with a right click on it: only the blocks and signs the builder placed, nothing that was there before. `Single Signs` (`Extras` tab) chooses if signs you place one by one have text on both sides or only on the front, or hides them so the tab only has the walls and two signs: use `/report`, and don't answer creeps.
  - Only the tab needs Infinity Item Editor. The tools and wall builders themselves work for anyone with this mod.
- **Instant command suggestions:**
  - `Chat Suggestions` (`Extras` tab) chooses if the list pops up while you type (default) or only when you press `Tab`.
  - Subcommands, flags, player names, durations and your saved reasons show at once instead of waiting for the server. The server's answer is added when it arrives.
  - For TotalFreedom's own commands only what fits is listed: `/moblimiter allow` lists the blocked mobs, `/moblimiter block` only mobs, `/enchant add` what fits the held item, and numbers have useful values. The blocked mobs and limits are read from what `/moblimiter` prints, so run it once after joining.
  - Every subcommand, flag and useful value of TotalFreedomMod and Sundries says what it does, such as `/economy apy` (the yearly interest on savings), its limits and who can use it. The `All Commands` tab shows the same when you hover a command.
  - Options of other plugins are remembered after the server has listed them once (`config/tfmadminpanel/suggestions.json`; names, IPs and messages aren't saved).
  - Player names also match on the middle of a name or a nickname.
- **Hidden killers in death messages:**
  - Weapons with another damage type (such as starve swords) show as `death.attack.starve.item` or "starved to death". These now name the killer and the weapon: "X starved to death, killed by Y using [ISOH]". Hover the weapon to see it.
- **Clear all reports:**
  - `Clear All Reports` (`Extras` tab), `/clearreports`, or `[Handle all]` next to `/report list` reads every page and marks each report as handled. Reports made against other players meanwhile stay open. `/clearreports` again stops it. A bar at the top shows how many are cleared and left; the server's messages about it go to the game's log instead of chat. While the server can't load them (its Discord bot is down), it tries again for a minute.
- **Creative Kill Check (`[Check CK]`):**
  - Appends clickable `[Check CK]` (`/whois <killer>`) to PvP kill messages and prints a verdict banner with prefill-only buttons.
- **Clickable `[TP]` on Coordinate Alerts:**
  - Appends clickable `[TP]` to server coordinate alerts (e.g. `[ItemValidator]`, `[EntitySizeGuard]`, CoreProtect headers) and to the chunks with the most entities in `/tps`. It uses `/co teleport` if the line names the world, so it also works from another one, and `/tppos` if it doesn't.
  - On tfreedom.org, clicked commands that only teleport you or look something up run at once, without the game asking first. It still asks for everything else, as anyone can hide a command in a message.
- **Integrated Eagler Bot Detector:**
  - Prepends red **`[BOT] `** to Tab list entries and above-head nametags + sends clickable alerts.
  - Toggleable in the **Spy** tab or via `/eaglerbot toggle` and `/eaglerbot autoban` (`autoban` is OFF by default).
- **Draggable Chat Macro Dock & Full Admin Panel (`P`):**
  - Floating chat dock is **OFF by default** (can be enabled anytime from the `P` panel).
  - Whole-window UI scaling (any size), corner resize, and 7 tabs (**Macros**, **Punish**, **Spy**, **All Commands**, **PH**, **Rules**, **Intel**).
- **Readable Ban Timestamps:**
  - Rewrites raw UTC ban/history timestamps into human-readable durations (`for 1d 2h`, `3h 12m ago`) with the exact UTC timestamp preserved on hover.

## Credits

- **Eagler Bot Detector** — original **Eagler Bots** (`eagler-bot-tags`) detection logic & mixin design by **Sceptor**.
- **Clownfish Guard** — the idea behind the Knockback Guard.
- **ChatPatches** — optional right-click context menu integration targets [ChatPatches](https://github.com/mrbuilder1961/ChatPatches) by **obro1961**.

## Building

Requires **Java 25**.

```bash
# Fabric 26.3 / 26.4 / 26.4.1
./gradlew build
./gradlew build -Pminecraft_version=26.4 -Pminecraft_dep=~26.4 -Pfabric_api_version=0.169.4+26.4 -Pversion=1.0.0+26.4
./gradlew build -Pminecraft_version=26.4.1 -Pminecraft_dep=~26.4.1 -Pfabric_api_version=0.170.1+26.4.1 -Pversion=1.0.0+26.4.1

# NeoForge 26.3 / 26.4 / 26.4.1
./gradlew -p neoforge jar -Pmc_version=26.3 -Pneoforge_version=26.3.0.119
./gradlew -p neoforge jar -Pmc_version=26.4 -Pneoforge_version=26.4.0.34-beta
./gradlew -p neoforge jar -Pmc_version=26.4.1 -Pneoforge_version=26.4.1.7-beta

# Forge 26.3 / 26.4 / 26.4.1
./gradlew -p forge jar -Pmc_version=26.3 -Pforge_version=26.3-66.1.13
./gradlew -p forge jar -Pmc_version=26.4 -Pforge_version=26.4-67.0.8
./gradlew -p forge jar -Pmc_version=26.4.1 -Pforge_version=26.4.1-68.0.2
```
