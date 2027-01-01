package tfmadminpanel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Every command of TotalFreedomMod (752a69b) and Sundries (35b2790), checked against their source and ranks.json on
 * 1 January 2027, plus the server's other plugins, tagged with category and minimum required rank access.
 */
public final class TfmCommands {
    public enum Rank {
        PLAYER("Player", 0, 0xFFF4F5EF),
        OP("OP", 1, 0xFF55FF55),
        SA("SA", 2, 0xFFFFB347),
        SRA("SrA", 3, 0xFFFF55FF),
        CONSOLE("Console", 4, 0xFFFF5F66);

        public final String label;
        public final int level;
        public final int color;

        Rank(String label, int level, int color) {
            this.label = label;
            this.level = level;
            this.color = color;
        }
    }

    public record CmdEntry(String name, String aliases, String category, Rank minRank, String usage, String desc) {
        /** Human-readable parameter syntax showing exact argument order & flags. */
        public String syntax() {
            return switch (name) {
                case "ban" -> "/ban [-s] [-nrb] <player> [reason]";
                case "tempban" -> "/tempban [-s] [-rb] [-b] <player> [duration] [reason]";
                case "kick" -> "/kick [-s] <player> [reason]";
                case "unban" -> "/unban [-s] [-r] <player>";
                case "banip" -> "/banip <player|ip> [reason]";
                case "permban" -> "/permban <add <name> [ip...] | ip <ip> [reason] | remove <name|ip> | reload>";
                case "baninfo" -> "/baninfo <name|ip>";
                case "banlist" -> "/banlist [purge]";
                case "permbanlist" -> "/permbanlist [page]";
                case "stfu" -> "/stfu <<player> [reason] | list | purge | all>";
                case "lockup" -> "/lockup <<player> | off <p|ip> | list | all | purge>";
                case "freeze" -> "/freeze [on | off | purge | <player> [on|off]]";
                case "cage" -> "/cage <<player> [outer inner] | -s <player> | purge>";
                case "blockcmd" -> "/blockcmd <-a | purge | <player>>";
                case "strikes" -> "/strikes <add | remove | clear <player> | purge>";
                case "punishmenthistory" -> "/ph <player|ip> [page] | /ph revoke <id>";
                case "ro" -> "/ro <block> [radius] [player]";
                case "whohas" -> "/whohas [-clear] <item>";
                case "restrictblock" -> "/rb [on | off | block <blk> | remove <blk> | clear]";
                case "protectarea" -> "/protect <list | clear | info [area] | create|update|delete|flags <area> | addmember|removemember|addowner|removeowner <area> <player> | flag <area> <flag> [allow | deny | command]>";
                case "settings" -> "/settings [toggle | set] <setting> [value...]";
                case "whitelist" -> "/whitelist <on | off | list | count | add <player> | remove <player> | addall>";
                case "moblimiter" -> "/moblimiter [true | false | limit <n> | block <mob> | allow <mob> | chunk <entity> <n> | global <entity> <n> | clearchunk <entity> | clearglobal <entity>]";
                case "saconfig" -> "/saconfig <list | reload | info <admin>>";
                case "myadmin" -> "/myadmin <clearips | setlogin <message> | clearlogin | display <title | rank | auto>>";
                case "manageworld" -> "/mw <guest <add | remove> <world> <player> | guest <list | purge> <world> | time <world> <time> | weather <world> <weather>>";
                case "cmdspy" -> "/cmdspy [ops | admins | all | off | sound <id> | regex <pat|clear>]";
                case "signspy", "bookspy", "potionspy" -> "/" + name + " [ops | admins | all | off]";
                case "list" -> "/list [-a | -i | -f]";
                case "opall" -> "/opall [-c | -s]";
                case "creative", "survival", "adventure", "spectator" -> "/" + name + " [-a | player]";
                case "enchant" -> "/enchant <list|addall|reset|add <e> [lvl]|remove <e>>";
                case "tag" -> "/tag <set [-s] <tag> | list | off | clear <player> | clearall>";
                case "nickname" -> "/nick <<nick> | set <p> <nick> | clean | clear [p] | clearall | off>";
                case "title" -> "/title [list | info <title> | of <player>]";
                case "fuckoff" -> "/fuckoff <on [radius=25] | off>";
                case "invis" -> "/invis [clear]";
                case "expel" -> "/expel [radius=20] [strength=5]";
                case "mobpurge" -> "/mobpurge [world] [chunkX chunkZ | batchSize]";
                case "potion" -> "/potion <list | clear [p] | clearall | add <type> <dur> <amp> [p] | remove <type> [p]>";
                case "jumppads" -> "/jumppads <on | off | info | mode <mode> | strength <n>>";
                case "report list" -> "/report list [player] [page]";
                case "reaction" -> "/reaction toggle <sound | title_bar>";
                case "reaction blacklist" -> "/reaction blacklist <add <player> | remove <player> | list>";
                case "wallet" -> "/wallet [player]";
                case "pay" -> "/pay <player> <amount>";
                case "baltop" -> "/baltop [page]";
                case "coinflip" -> "/coinflip <heads | tails> <amount>";
                case "gravitygun" -> "/gravitygun [optin | optout | release <player>]";
                case "portalgun" -> "/portalgun [menu | mode <any | restrictive>]";
                case "bank" -> "/bank [deposit | withdraw | save | unsave | repay | donate <amount> | loan]";
                case "economy" -> "/economy [info <player> | pay <player> <amount> | loan <player> <amount> <interest%> <frequency> <installments> | tax <player> <percent> | mint <amount> | apy <percent>]";
                case "gamemode" -> "/gamemode <creative | survival | adventure | spectator> [-a | player]";
                case "repair" -> "/repair [hand | all]";
                case "loom" -> "/loom [-a]";
                case "sundries" -> "/sundries [reload]";
                case "clearinventory" -> "/clearinventory [all | player]";
                case "enderchest" -> "/enderchest [player]";
                case "exp" -> "/exp [<player> | set|give|take <amount>[L] [player] | reset [player]]";
                case "itemlore" -> "/itemlore <add <text> | set <line> <text> | clear>";
                case "itemname" -> "/itemname [name]";
                case "item" -> "/item <item> [amount]";
                case "more" -> "/more [amount]";
                case "book" -> "/book [title <title> | author <author>]";
                case "hat" -> "/hat [remove]";
                case "skull" -> "/skull [player]";
                case "ignore" -> "/ignore [player]";
                case "ping" -> "/ping [message]";
                case "info" -> "/info [page]";
                case "radar" -> "/radar [radius=200]";
                case "getpos" -> "/getpos [player]";
                case "playtime" -> "/playtime [player]";
                case "broadcast" -> "/broadcast <message>";
                case "me" -> "/me <action>";
                case "powertool" -> "/powertool [command]";
                case "adminchat" -> "/adminchat [message]";
                case "ptime" -> "/ptime <get | reset | time> [player]";
                case "chat", "announce", "say", "rawsay", "consolesay", "r" -> "/" + name + " <message>";
                case "gchat", "msg" -> "/" + name + " <player> <message>";
                case "gcmd" -> "/gcmd <player> <command>";
                case "wildcard" -> "/wildcard <command with ? for the name>";
                case "mail" -> "/mail [read [page] | send <player> <message> | clear [number] | sendall <message>]";
                case "pweather" -> "/pweather <get | reset | sun | storm> [player]";
                case "speed", "walkspeed", "flyspeed" -> "/" + name + " <0-10> [player]";
                case "god", "fly", "heal", "feed", "back", "afk", "spawn", "homes", "tptoggle", "msgtoggle", "tpaccept", "tpdeny", "tpacancel", "rank", "op", "findip",
                     "deafen" -> "/" + name + " [player]";
                case "warn" -> "/warn <player> <reason>";
                case "crash" -> "/crash <player> [method]";
                case "alts" -> "/alts [player <player> | ip <ip>]";
                case "alts ip" -> "/alts ip <ip>";
                case "unbanip" -> "/unbanip <ip>";
                case "tp" -> "/tp <player> [target]";
                case "tppos" -> "/tppos <x> <y> <z>";
                case "home" -> "/home [name] | /home <player> <name>";
                case "delhome" -> "/delhome <name> | /delhome <player> <name>";
                case "sethome" -> "/sethome [name]";
                case "warp" -> "/warp [name]";
                case "setwarp", "delwarp", "createkit", "delkit", "showkit" -> "/" + name + " <name>";
                case "warps", "kits" -> "/" + name + " [page]";
                case "kit" -> "/kit [name] [player]";
                case "worldtp" -> "/worldtp <world>";
                case "entitywipe" -> "/entitywipe [world]";
                case "spawnmob" -> "/spawnmob <mob> [amount]";
                case "landmine" -> "/landmine [radius | list]";
                case "mp44" -> "/mp44 <draw | sling>";
                case "trail" -> "/trail [on | off]";
                case "realname" -> "/realname <nickname>";
                case "nicknyan" -> "/nicknyan <nick | off>";
                case "vanish" -> "/vanish [-s]";
                case "totalfreedommod" -> "/totalfreedommod [reload]";
                case "plugincontrol" -> "/plugincontrol <list | enable <plugin> | disable <plugin> | reload <plugin>>";
                case "rankconfig" -> "/rankconfig [list | create <id> | edit <rank> | delete <rank> | set <rank> <property> <value> | setrank <player> <rank> | reload | save]";
                case "sshtotp" -> "/sshtotp <identity>";
                default -> {
                    String s = usage.startsWith("/") ? usage : "/" + usage;
                    yield s.replace("{player}", "<player>")
                            .replace("{duration}", "<duration>")
                            .replace("{reason}", "[reason]")
                            .replace("{time}", "<time>")
                            .replace("{radius}", "<radius>")
                            .trim();
                }
            };
        }

        /** Human-readable breakdown of what each flag/argument does, shown on hover in the All/Commands tab. */
        public List<String> argHelp() {
            List<String> out = new ArrayList<>(List.of(desc));
            out.addAll(CommandArgs.help(name));
            return out;
        }

        public boolean matches(String query, String catFilter, String rankFilter) {
            if (catFilter != null && !catFilter.isEmpty() && !catFilter.equals("All") && !category.equalsIgnoreCase(catFilter)) {
                return false;
            }
            if (rankFilter != null && !rankFilter.isEmpty() && !rankFilter.equals("All")) {
                if (!matchesRankFilter(rankFilter)) return false;
            }
            if (query == null || query.isBlank()) return true;
            String q = query.toLowerCase(Locale.ROOT).trim();
            return name.toLowerCase(Locale.ROOT).contains(q)
                    || aliases.toLowerCase(Locale.ROOT).contains(q)
                    || desc.toLowerCase(Locale.ROOT).contains(q)
                    || category.toLowerCase(Locale.ROOT).contains(q)
                    || minRank.label.toLowerCase(Locale.ROOT).contains(q);
        }

        private boolean matchesRankFilter(String rankFilter) {
            return switch (rankFilter) {
                case "Player" -> minRank == Rank.PLAYER;
                case "OP" -> minRank == Rank.OP;
                case "SA" -> minRank == Rank.SA;
                case "SrA" -> minRank == Rank.SRA;
                case "Console" -> minRank == Rank.CONSOLE;
                default -> true;
            };
        }
    }

    public static final List<String> CATEGORIES = List.of("All", "Punish", "Spy", "Server", "World", "Fun", "Shop", "Player", "Plugins", "Console");
    public static final List<String> RANK_FILTERS = List.of("All", "Player", "OP", "SA", "SrA", "Console");

    public static final List<CmdEntry> ALL = List.of(
            // --- Punish & Moderation ---
            new CmdEntry("ban", "gtfo", "Punish", Rank.SA, "ban {player} {reason}", "Ban online/offline player + known IPs (flags: -s, -nrb)"),
            new CmdEntry("tempban", "tban, noob", "Punish", Rank.SA, "tempban {player} {duration} {reason}", "Temporarily banish/ban player (flags: -s, -rb, -b for kick-ban)"),
            new CmdEntry("kick", "k", "Punish", Rank.SA, "kick {player} {reason}", "Kick a player (flag: -s)"),
            new CmdEntry("banip", "", "Punish", Rank.SA, "banip {player} {reason}", "Ban an IP, or all known IPs of a player, for 24h"),
            new CmdEntry("banname", "", "Punish", Rank.SA, "banname {player} {reason}", "Ban a specific username"),
            new CmdEntry("unban", "", "Punish", Rank.SA, "unban {player}", "Unban/release banish for player + linked IPs (flags: -s, -r)"),
            new CmdEntry("unbanip", "", "Punish", Rank.SA, "unbanip ", "Unban an IP address (needs the IP, not a name)"),
            new CmdEntry("baninfo", "checkban", "Punish", Rank.SA, "baninfo {player}", "Show ban info by username or partial IP"),
            new CmdEntry("banlist", "", "Punish", Rank.OP, "banlist", "Show all banned players/IPs (SrA: 'banlist purge')"),
            new CmdEntry("permbanlist", "pbanlist", "Punish", Rank.OP, "permbanlist", "Show permanently banned players and IPs [page]"),
            new CmdEntry("stfu", "mute", "Punish", Rank.SA, "stfu {player} {reason}", "Mute player with brute force (or: list, purge, all)"),
            new CmdEntry("lockup", "", "Punish", Rank.SA, "lockup {player}", "24h mute+blind+freeze+blockcmd (or: off <p|ip>, list, all, purge)"),
            new CmdEntry("freeze", "fr", "Punish", Rank.SA, "freeze {player}", "Freeze player(s) (append on / off)"),
            new CmdEntry("cage", "", "Punish", Rank.SA, "cage {player}", "Place a cage around someone (use -s to uncage, or 'cage purge')"),
            new CmdEntry("blockcmd", "blockcommands, blockcommand, bc, bcmd", "Punish", Rank.SA, "blockcmd {player}", "Block all commands for a player (or: -a, purge)"),
            new CmdEntry("warn", "", "Punish", Rank.SA, "warn {player} {reason}", "Warn a player (shows on-screen title, bypasses /ignore)"),
            new CmdEntry("smite", "", "Punish", Rank.SA, "smite {player} {reason}", "Smite a player down with lightning"),
            new CmdEntry("strikes", "strike", "Punish", Rank.SA, "strikes add {player}", "Manage strikes: add / remove / clear <player>, or purge"),
            new CmdEntry("punishmenthistory", "ph", "Punish", Rank.SA, "punishmenthistory {player}", "Open punishment history book GUI (or: /ph revoke <id>)"),
            new CmdEntry("findip", "ips, ip", "Punish", Rank.SA, "findip {player}", "Show all IPs registered to a player"),
            new CmdEntry("seen", "", "Punish", Rank.OP, "seen {player}", "When a player was last online, first join and playtime (SA: ban reason, UUID and IP). Takes names only"),
            new CmdEntry("alts", "", "Punish", Rank.SA, "alts player {player}", "TFM 7.0 fast alt check by player (/alts player <player>)"),
            new CmdEntry("alts ip", "", "Punish", Rank.SA, "alts ip ","TFM 7.0 fast alt check by IP (/alts ip <ip>)"),
            new CmdEntry("whois", "", "Punish", Rank.SA, "whois {player}", "Everything about an online player: nickname, IP, place, coins, game mode, god mode, vanish, mute..."),
            new CmdEntry("premium", "prem", "Punish", Rank.SA, "premium {player}", "Validate if an account is premium"),
            new CmdEntry("deop", "", "Punish", Rank.SA, "deop {player}", "Deop a player"),
            new CmdEntry("autoclear", "", "Punish", Rank.SA, "autoclear {player}", "Toggle auto inventory clear on join"),
            new CmdEntry("autotp", "", "Punish", Rank.SA, "autotp {player}", "Toggle auto teleport on join"),
            new CmdEntry("crash", "fuckup", "Punish", Rank.SA, "crash {player}", "Crash the specified player [method]"),
            new CmdEntry("report", "", "Punish", Rank.OP, "report {player} {reason}", "Report a player for admins to see"),
            new CmdEntry("report list", "", "Punish", Rank.SA, "report list", "List open reports, with click to teleport [player] [page]"),
            new CmdEntry("report handle", "", "Punish", Rank.SA, "report handle {player}", "Mark a player's reports as handled"),
            new CmdEntry("shush", "shdwo", "Punish", Rank.SA, "shush {player}", "Silently hide a player's chat from others (run again to undo)"),
            new CmdEntry("reaction blacklist", "", "Punish", Rank.SA, "reaction blacklist add {player}", "Bar a player from chat reactions: add | remove | list"),

            // --- Spy & Chat ---
            new CmdEntry("adminchat", "o, ac", "Spy", Rank.SA, "adminchat ", "Private admin chat (no args toggles on/off)"),
            new CmdEntry("announce", "", "Spy", Rank.SA, "announce ", "Make a server announcement"),
            new CmdEntry("say", "", "Spy", Rank.SA, "say ", "Broadcast message as console with sender name"),
            new CmdEntry("rawsay", "", "Spy", Rank.SRA, "rawsay ", "Broadcast message with colors (SrA)"),
            new CmdEntry("cleanchat", "cc, clearchat", "Spy", Rank.SA, "cleanchat", "Clear the chat for everyone"),
            new CmdEntry("cmdspy", "commandspy, cspy", "Spy", Rank.SA, "cmdspy ops", "Spy on commands: ops | admins | all | off | sound | regex"),
            new CmdEntry("signspy", "sspy", "Spy", Rank.SA, "signspy ops", "Spy on sign edits: ops | admins | all | off"),
            new CmdEntry("bookspy", "bspy", "Spy", Rank.SA, "bookspy ops", "Spy on book edits: ops | admins | all | off"),
            new CmdEntry("potionspy", "potspy", "Spy", Rank.SA, "potionspy ops", "Spy on potion usage: ops | admins | all | off"),
            new CmdEntry("gchat", "", "Spy", Rank.SA, "gchat {player} ", "Send a chat message as someone else"),
            new CmdEntry("gcmd", "", "Spy", Rank.SA, "gcmd {player} ", "Run a command as someone else"),
            new CmdEntry("chat", "c, fuckofcom", "Spy", Rank.OP, "chat ", "Send a chat message bypassing MS chat verification"),
            new CmdEntry("joinmessages", "jlm, togglejoinmessages", "Spy", Rank.PLAYER, "joinmessages", "Toggle visibility of join/leave messages"),
            new CmdEntry("invis", "", "Spy", Rank.SA, "invis", "Show invisible players (or 'invis clear')"),

            // --- Server & Admin Management ---
            new CmdEntry("entitywipe", "ew, rd", "Server", Rank.SA, "entitywipe", "Remove lag entities (items, minecarts, boats) [world]"),
            new CmdEntry("mobpurge", "mp", "Server", Rank.SA, "mobpurge", "Purge all mobs in all worlds [world]"),
            new CmdEntry("aeclear", "aec", "Server", Rank.SA, "aeclear", "Remove all area-of-effect clouds"),
            new CmdEntry("purgeall", "", "Server", Rank.SA, "purgeall", "Purge everything (entities, mutes, freezes, lockups, cages)"),
            new CmdEntry("moblimiter", "", "Server", Rank.SA, "moblimiter", "Control which mobs and how many entities can spawn"),
            new CmdEntry("ro", "", "Server", Rank.SA, "ro tnt 50 {player}", "Remove blocks of a type in radius of players"),
            new CmdEntry("whohas", "wh", "Server", Rank.SA, "whohas tnt", "See who has an item (add -clear to remove)"),
            new CmdEntry("restrictblock", "rb", "Server", Rank.SA, "restrictblock", "Control restricted blocks: on | off | block | remove | clear"),
            new CmdEntry("protectarea", "protectregion, protect", "Server", Rank.SA, "protectarea list", "Protected areas: who owns them, who can build there, and what's allowed (flags)"),
            new CmdEntry("disguisetoggle", "dtoggle", "Server", Rank.SA, "disguisetoggle", "Toggle the disguise plugin"),
            new CmdEntry("undisguiseall", "uall", "Server", Rank.SA, "undisguiseall", "Undisguise all players on the server"),
            new CmdEntry("settings", "toggle, set, tfset", "Server", Rank.SA, "settings toggle redstone", "Modify TFM server settings/flags (toggle | set)"),
            new CmdEntry("whitelist", "", "Server", Rank.OP, "whitelist list", "See the whitelist: list | count (SA: on | off | add | remove | addall)"),
            new CmdEntry("wildcard", "", "Server", Rank.SA, "wildcard ", "Run any command on all users (? = username)"),
            new CmdEntry("saconfig", "", "Server", Rank.SA, "saconfig list", "The admin list: list | reload | info <admin>"),
            new CmdEntry("myadmin", "", "Server", Rank.SA, "myadmin ", "Manage your admin entry: clearips | setlogin | clearlogin | display"),
            new CmdEntry("sqlstatus", "", "Server", Rank.SA, "sqlstatus", "Show database connection pool health"),
            new CmdEntry("totalfreedommod", "tfm", "Server", Rank.PLAYER, "totalfreedommod", "Show TFM info (SA: 'tfm reload')"),
            new CmdEntry("link", "", "Server", Rank.SA, "link", "Generate one-time Discord admin link code"),
            new CmdEntry("deafen", "", "Server", Rank.SRA, "deafen", "Make some noise for everyone, or one player (SrA)"),
            new CmdEntry("sundries", "tfs", "Server", Rank.PLAYER, "sundries", "Show Sundries info (SA: 'sundries reload')"),
            new CmdEntry("fuckoff", "", "Server", Rank.SRA, "fuckoff on 25", "Push everyone away: on [radius] | off (SrA)"),

            // --- World & Teleport ---
            new CmdEntry("spawn", "", "World", Rank.PLAYER, "spawn", "Teleport to server spawn [player]"),
            new CmdEntry("localspawn", "worldspawn, gotospawn", "World", Rank.PLAYER, "localspawn", "Teleport to spawn point of current world"),
            new CmdEntry("setspawn", "", "World", Rank.SA, "setspawn", "Set the server spawn to your current location"),
            new CmdEntry("worldtp", "wtp, tpw, tpworld, world", "World", Rank.PLAYER, "worldtp ", "Teleport to a world"),
            new CmdEntry("manageworld", "mw, worlds, tfw, tfworlds", "World", Rank.SA, "manageworld ", "Manage a TFM world: guest | time | weather"),

            // --- Player & Utility ---
            new CmdEntry("list", "who", "Player", Rank.PLAYER, "list", "List real names of online players (flags: -a, -i, -f)"),
            new CmdEntry("radar", "near, nearby", "Player", Rank.PLAYER, "radar", "Show nearby players sorted by distance [radius]"),
            new CmdEntry("playtime", "", "Player", Rank.OP, "playtime {player}", "How long you or a player played: total, active and AFK"),
            new CmdEntry("rank", "", "Player", Rank.PLAYER, "rank {player}", "Show rank of yourself or a player"),
            new CmdEntry("realname", "", "Player", Rank.OP, "realname {player}", "Find the real name of a nicknamed player"),
            new CmdEntry("nickname", "nick", "Player", Rank.OP, "nickname ", "Manage nicknames: <nick> | set <p> <nick> | clean | clear | clearall"),
            new CmdEntry("nicknyan", "", "Player", Rank.OP, "nicknyan ", "Nyanify your nickname (<nick> | off)"),
            new CmdEntry("tag", "", "Player", Rank.OP, "tag ", "Set prefix: set [-s] <tag> | list | off | clear <p> | clearall"),
            new CmdEntry("title", "titles", "Player", Rank.OP,"title list", "Look up player titles: list | info <title> | of <player>"),
            new CmdEntry("op", "", "Player", Rank.OP, "op {player}", "Make a player operator"),
            new CmdEntry("opall", "", "Player", Rank.OP, "opall", "Op everyone on the server (flags: -c, -s)"),
            new CmdEntry("ops", "", "Player", Rank.OP, "ops", "Manage operators"),
            new CmdEntry("creative", "gmc", "Player", Rank.OP, "creative {player}", "Set gamemode to creative (or -a)"),
            new CmdEntry("survival", "gms", "Player", Rank.OP, "survival {player}", "Set gamemode to survival (or -a)"),
            new CmdEntry("adventure", "gma", "Player", Rank.OP, "adventure {player}", "Set gamemode to adventure (or -a)"),
            new CmdEntry("spectator", "gmsp", "Player", Rank.OP, "spectator {player}", "Set gamemode to spectator (or -a)"),
            new CmdEntry("gamemode", "gm", "Player", Rank.OP, "gamemode creative {player}", "Set any gamemode: <mode> [player | -a]"),
            new CmdEntry("enchant", "", "Player", Rank.OP, "enchant list", "Enchant held item: list | addall | reset | add <ench> [lvl] | remove"),
            new CmdEntry("potion", "", "Player", Rank.OP, "potion list", "Manipulate potion effects (duration in ticks)"),
            new CmdEntry("attributelist", "", "Player", Rank.OP, "attributelist", "List all possible entity attributes"),
            new CmdEntry("reaction", "", "Player", Rank.PLAYER, "reaction toggle sound", "Turn chat reaction sounds or the title bar on/off"),
            new CmdEntry("admininfo", "si, ai, staffinfo", "Player", Rank.OP, "admininfo", "Information on how to apply for admin"),

            // --- Fun ---
            new CmdEntry("orbit", "", "Fun", Rank.SA, "orbit {player}", "Launch a player straight to the Moon!"),
            new CmdEntry("expel", "", "Fun", Rank.SA, "expel 10 2", "Push people away from you [radius] [strength]"),
            new CmdEntry("jumppads", "launchpads, jp", "Fun", Rank.SRA, "jumppads info", "Manage jumppads: on | off | info | mode | strength"),
            new CmdEntry("landmine", "", "Fun", Rank.OP, "landmine", "Set a landmine trap"),
            new CmdEntry("mp44", "", "Fun", Rank.OP, "mp44 draw", "Modern weaponry: draw | sling"),
            new CmdEntry("spawnmob", "", "Fun", Rank.OP, "spawnmob ", "Spawn any mob <type> [amount]"),
            new CmdEntry("trail", "", "Fun", Rank.SA, "trail on", "Pretty rainbow trails, on or off"),
            new CmdEntry("cake", "", "Fun", Rank.SA, "cake", "For the people that are still alive"),
            new CmdEntry("cookie", "", "Fun", Rank.SA, "cookie", "For those who have no friends"),
            new CmdEntry("hack", "", "Fun", Rank.OP, "hack", "Easter egg: pretend to hack the server"),

            // --- Economy & Shop (items must be bought in /shop first) ---
            new CmdEntry("shop", "", "Shop", Rank.PLAYER, "shop", "Browse and buy shop items"),
            new CmdEntry("wallet", "bal, balance", "Shop", Rank.PLAYER, "wallet {player}", "Check your balance or another player's"),
            new CmdEntry("pay", "", "Shop", Rank.PLAYER, "pay {player} ", "Pay another player from your wallet"),
            new CmdEntry("baltop", "", "Shop", Rank.PLAYER, "baltop", "Show the richest players"),
            new CmdEntry("bank", "", "Shop", Rank.PLAYER, "bank", "Your accounts: deposit | withdraw | save | unsave | repay | donate <amount>, or your loan"),
            new CmdEntry("economy", "eco", "Shop", Rank.SRA, "economy", "Manage the server's bank and economy. Alone, it shows all coins there are"),
            new CmdEntry("coinflip", "", "Shop", Rank.PLAYER, "coinflip heads ", "Wager coins on a coin flip"),
            new CmdEntry("loginmessages", "", "Shop", Rank.PLAYER, "loginmessages", "Browse and select custom login messages"),
            new CmdEntry("gravitygun", "", "Shop", Rank.PLAYER, "gravitygun", "Get the Gravity Gun, or choose if others may pick you up"),
            new CmdEntry("gravitygun release", "", "Shop", Rank.SA, "gravitygun release {player}", "Free a player held by a Gravity Gun"),
            new CmdEntry("portalgun", "", "Shop", Rank.PLAYER, "portalgun", "Get a Portal Gun or configure it"),
            new CmdEntry("grapplinghook", "", "Shop", Rank.PLAYER, "grapplinghook", "Get a Grappling Hook"),
            new CmdEntry("chickenlauncher", "", "Shop", Rank.PLAYER, "chickenlauncher", "Get a Chicken Launcher"),
            new CmdEntry("paintbomb", "", "Shop", Rank.PLAYER, "paintbomb", "Get a Paint Bomb"),
            new CmdEntry("fireball", "", "Shop", Rank.PLAYER, "fireball", "Get a Fire Ball charge"),
            new CmdEntry("rideablepearl", "", "Shop", Rank.PLAYER, "rideablepearl", "Get a Rideable Ender Pearl"),
            new CmdEntry("torrentwhistle", "", "Shop", Rank.PLAYER, "torrentwhistle", "Get a Torrent Whistle"),
            new CmdEntry("architectsruler", "", "Shop", Rank.PLAYER, "architectsruler", "Get an Architect's Ruler"),
            new CmdEntry("discoarmour", "", "Shop", Rank.PLAYER, "discoarmour", "Put on your Disco Armour"),

            // --- Installed Server Plugins (OpenInv, Essentials, FAWE, LibsDisguises, FancyHolograms, HDB, SkinsRestorer, GSit) ---
            new CmdEntry("openinv", "oi", "Plugins", Rank.SA, "openinv {player}", "[OpenInv] View/edit a player's inventory (online or offline)"),
            new CmdEntry("openender", "oe", "Plugins", Rank.SA, "openender {player}", "[OpenInv] View/edit a player's ender chest"),
            new CmdEntry("searchinv", "", "Plugins", Rank.SA, "searchinv tnt", "[OpenInv] Search all player inventories for an item"),
            new CmdEntry("searchender", "se", "Plugins", Rank.SA, "searchender tnt", "[OpenInv] Search all ender chests for an item"),
            new CmdEntry("anychest", "anycontainer", "Plugins", Rank.SA, "anychest", "[OpenInv] Toggle opening blocked chests silently"),
            new CmdEntry("vanish", "v", "Spy", Rank.SA, "vanish", "Turn invisible to other players, or visible again (flag: -s)"),
            new CmdEntry("socialspy", "", "Plugins", Rank.SA, "socialspy", "[Essentials] Toggle spying on private messages"),
            new CmdEntry("sudo", "", "Plugins", Rank.SA, "sudo {player} ", "[Essentials] Force a player to run a command or chat"),
            // Sundries, the server's own replacement for Essentials
            new CmdEntry("invsee", "", "Player", Rank.SA, "invsee {player}", "Open a player's inventory, also when they're offline"),
            new CmdEntry("enderchest", "ec, echest, endersee", "Player", Rank.OP, "enderchest {player}", "Open your ender chest (SA: or a player's, also when they're offline)"),
            new CmdEntry("clearinventory", "ci, clear, clean, clearinvent", "Player", Rank.OP, "clearinventory {player}", "Clear your inventory but not your armor, or with 'all' that too (SA: or a player's)"),
            // Its other alias, /bc, belongs to /blockcmd
            new CmdEntry("broadcast", "bcast", "Player", Rank.OP, "broadcast ", "Send a message to the whole server"),
            new CmdEntry("me", "action, describe", "Player", Rank.OP, "me ", "Say in chat what you're doing"),
            new CmdEntry("ignore", "", "Player", Rank.OP, "ignore {player}", "Hide a player's chat, messages, mail and teleport requests, or stop it. Doesn't work on admins"),
            new CmdEntry("item", "i", "Player", Rank.OP, "item ", "Get an item: <item> [amount up to 64]"),
            new CmdEntry("itemname", "iname, itemrename, irename", "Player", Rank.OP, "itemname ", "Name the item you hold, with colors, or clear its name"),
            new CmdEntry("itemlore", "lore, ilore", "Player", Rank.OP, "itemlore add ", "Edit the lore of the item you hold: add | set | clear"),
            new CmdEntry("book", "", "Player", Rank.OP, "book", "Unlock a signed book for editing or lock it again, or change its title (SA: or author)"),
            new CmdEntry("hat", "", "Player", Rank.OP, "hat", "Wear the item you hold, or take it off with 'remove'"),
            new CmdEntry("more", "", "Player", Rank.OP, "more", "Fill up the stack you hold [amount]"),
            new CmdEntry("skull", "head", "Player", Rank.OP, "skull {player}", "Get your head, or any player's"),
            new CmdEntry("exp", "xp", "Player", Rank.OP, "exp", "Show or change experience: set | give | take | reset. 30L is 30 levels"),
            new CmdEntry("powertool", "pt", "Player", Rank.OP, "powertool ", "Make the item you hold run a command on left click, or stop it with no command"),
            new CmdEntry("powertoollist", "ptlist", "Player", Rank.OP, "powertoollist", "List your powertools"),
            new CmdEntry("powertooltoggle", "ptt, pttoggle", "Player", Rank.OP, "powertooltoggle", "Turn all your powertools on or off"),
            new CmdEntry("ping", "pong, echo", "Player", Rank.OP, "ping", "Show your ping"),
            new CmdEntry("tps", "lagcheck, lagsource", "Server", Rank.OP, "tps", "How well the server runs (SA: also the chunks with the most entities)"),
            new CmdEntry("info", "", "Player", Rank.PLAYER, "info", "Pages about the server: rules, discord, vote, forum"),
            new CmdEntry("rules", "", "Player", Rank.PLAYER, "rules", "Show the server's rules"),
            new CmdEntry("discord", "", "Player", Rank.PLAYER, "discord", "Show the link to the Discord"),
            new CmdEntry("vote", "", "Player", Rank.PLAYER, "vote", "Show where to vote for the server"),
            new CmdEntry("forum", "", "Player", Rank.PLAYER, "forum", "Show the link to the forum"),
            new CmdEntry("getpos", "coords, position, whereami", "World", Rank.OP, "getpos {player}", "Show your coordinates (SA: or a player's)"),
            new CmdEntry("compass", "direction", "World", Rank.OP, "compass", "Show which way you're facing"),
            new CmdEntry("depth", "height", "World", Rank.OP, "depth", "Show how far you are above or below sea level"),
            new CmdEntry("jump", "j", "World", Rank.OP, "jump", "Teleport to the block you're looking at"),
            new CmdEntry("bottom", "", "World", Rank.OP, "bottom", "Teleport to the lowest safe spot below you"),
            new CmdEntry("tp", "teleport, tp2p, tpo", "World", Rank.OP, "tp {player}", "Teleport to a player, or one player to another. For coordinates use /tppos"),
            new CmdEntry("tphere", "s, tpohere", "World", Rank.SA, "tphere {player}", "Teleport a player to you"),
            new CmdEntry("tpoffline", "otp, offlinetp, tpoff", "World", Rank.SA, "tpoffline {player}", "Teleport to where a player logged out"),
            new CmdEntry("tppos", "", "World", Rank.SA, "tppos ", "Teleport to coordinates: <x> <y> <z>"),
            new CmdEntry("tpa", "call, tpask", "World", Rank.OP, "tpa {player}", "Ask to teleport to a player"),
            new CmdEntry("tpahere", "", "World", Rank.OP, "tpahere {player}", "Ask a player to teleport to you"),
            new CmdEntry("tpaccept", "tpyes", "World", Rank.OP, "tpaccept", "Accept a teleport request"),
            new CmdEntry("tpdeny", "tpno", "World", Rank.OP, "tpdeny", "Refuse a teleport request"),
            new CmdEntry("tptoggle", "", "World", Rank.OP, "tptoggle", "Turn being teleported to on or off"),
            new CmdEntry("tpacancel", "", "World", Rank.OP, "tpacancel", "Take back your teleport requests"),
            new CmdEntry("tpauto", "", "World", Rank.OP, "tpauto", "Accept every /tpa request by itself, on or off"),
            new CmdEntry("tpr", "tprandom, rtp", "World", Rank.OP, "tpr", "Teleport to a random place"),
            new CmdEntry("back", "return", "World", Rank.OP, "back", "Return to where you were before the last teleport"),
            new CmdEntry("top", "", "World", Rank.OP, "top", "Teleport to the highest block above you"),
            new CmdEntry("home", "", "World", Rank.OP, "home ", "Teleport to a home"),
            new CmdEntry("homes", "", "World", Rank.OP, "homes", "List your homes, or a player's"),
            new CmdEntry("sethome", "createhome", "World", Rank.OP, "sethome ", "Save a home where you are"),
            new CmdEntry("delhome", "remhome, rmhome", "World", Rank.OP, "delhome ", "Delete a home"),
            new CmdEntry("warp", "", "World", Rank.OP, "warp ", "Teleport to a warp"),
            new CmdEntry("warps", "", "World", Rank.OP, "warps", "List the warps"),
            new CmdEntry("setwarp", "createwarp", "World", Rank.OP, "setwarp ", "Create a warp where you are"),
            new CmdEntry("delwarp", "remwarp, rmwarp", "World", Rank.OP, "delwarp ", "Delete a warp"),
            new CmdEntry("kit", "", "Player", Rank.OP, "kit ", "Get a kit"),
            new CmdEntry("kits", "", "Player", Rank.OP, "kits", "List the kits"),
            new CmdEntry("createkit", "kitcreate, createk, kc, ck", "Player", Rank.OP, "createkit ", "Save your inventory as a kit"),
            new CmdEntry("showkit", "kitpreview, preview, kitshow", "Player", Rank.OP, "showkit ", "See what is in a kit"),
            new CmdEntry("delkit", "remkit, rmkit, deletekit", "Player", Rank.OP, "delkit ", "Delete one of your kits"),
            new CmdEntry("repair", "fix", "Player", Rank.OP, "repair", "Repair the item you hold, or everything"),
            new CmdEntry("workbench", "craft, wb", "Player", Rank.OP, "workbench", "Open a crafting table"),
            new CmdEntry("anvil", "", "Player", Rank.OP, "anvil", "Open an anvil"),
            new CmdEntry("smithing", "smithingtable", "Player", Rank.OP, "smithing", "Open a smithing table"),
            new CmdEntry("grindstone", "", "Player", Rank.OP, "grindstone", "Open a grindstone"),
            new CmdEntry("cartography", "cartographytable", "Player", Rank.OP, "cartography", "Open a cartography table"),
            new CmdEntry("loom", "", "Player", Rank.OP, "loom", "Open a loom"),
            new CmdEntry("disposal", "trash", "Player", Rank.OP, "disposal", "Open a bin. What is left in it is deleted when you close it"),
            new CmdEntry("suicide", "", "Player", Rank.OP, "suicide", "Kill yourself in the game"),
            new CmdEntry("god", "godmode, tgm", "Player", Rank.OP, "god", "Toggle invulnerability"),
            new CmdEntry("fly", "", "Player", Rank.OP, "fly", "Toggle flight"),
            new CmdEntry("heal", "", "Player", Rank.OP, "heal", "Heal yourself, or a player"),
            new CmdEntry("feed", "eat", "Player", Rank.OP, "feed", "Fill your hunger bar, or a player's"),
            new CmdEntry("speed", "speednt", "Player", Rank.OP, "speed 2", "Set your fly speed while you fly, or your walk speed"),
            new CmdEntry("walkspeed", "wspeed", "Player", Rank.OP, "walkspeed 2", "Set only your walk speed"),
            new CmdEntry("flyspeed", "fspeed", "Player", Rank.OP, "flyspeed 2", "Set only your fly speed"),
            new CmdEntry("ptime", "playertime", "Player", Rank.OP, "ptime day", "Change the time only for you"),
            new CmdEntry("pweather", "playerweather", "Player", Rank.OP, "pweather sun", "Change the weather only for you"),
            new CmdEntry("afk", "away", "Player", Rank.PLAYER, "afk", "Mark yourself as away"),
            new CmdEntry("msg", "tell, t, w, m, pm, whisper", "Player", Rank.OP, "msg {player} ", "Send a private message (/r to reply)"),
            new CmdEntry("r", "reply", "Player", Rank.OP, "r ", "Reply to the last private message"),
            new CmdEntry("rtoggle", "", "Player", Rank.OP, "rtoggle", "Choose if /r answers the last sender or the last person you wrote to"),
            new CmdEntry("msgtoggle", "", "Player", Rank.OP, "msgtoggle", "Turn receiving private messages on or off"),
            new CmdEntry("mail", "email", "Player", Rank.PLAYER, "mail read", "Messages for offline players: read | send <player> <message> | clear"),
            new CmdEntry("/undo", "", "Plugins", Rank.OP, "/undo", "[FAWE] Undo your last WorldEdit action"),
            new CmdEntry("/redo", "", "Plugins", Rank.OP, "/redo", "[FAWE] Redo your last WorldEdit action"),
            new CmdEntry("/drain", "", "Plugins", Rank.OP, "/drain 30", "[FAWE] Drain nearby water/lava pools"),
            new CmdEntry("/removenear", "", "Plugins", Rank.OP, "/removenear tnt 30", "[FAWE] Remove nearby blocks of a type"),
            new CmdEntry("/cancel", "", "Plugins", Rank.OP, "/cancel", "[FAWE] Cancel your current FAWE operation"),
            new CmdEntry("disguise", "d", "Plugins", Rank.OP, "disguise ", "[LibsDisguises] Disguise yourself as a mob/entity"),
            new CmdEntry("undisguise", "und, undis","Plugins", Rank.OP, "undisguise", "[LibsDisguises] Remove your disguise"),
            new CmdEntry("undisguiseplayer", "undplayer, undisplayer","Plugins", Rank.SA, "undisguiseplayer {player}", "[LibsDisguises] Remove a player's disguise"),
            new CmdEntry("holo", "hologram", "Plugins", Rank.OP, "holo list", "[FancyHolograms] Manage holograms: list | nearby | create | remove"),
            new CmdEntry("hdb", "", "Plugins", Rank.OP, "hdb", "[HeadDatabase] Open the HeadDatabase menu"),
            new CmdEntry("skin", "","Plugins", Rank.OP, "skin ", "[SkinsRestorer] Set or clear your skin ('skin set <name>' / 'skin clear')"),
            new CmdEntry("sit", "", "Plugins", Rank.PLAYER, "sit", "[GSit] Sit down on the current block"),

            // --- Console-Only Senior Commands ---
            new CmdEntry("permban", "", "Console", Rank.CONSOLE, "permban add {player}", "[Console/SrA] Permanent bans: add <name> | ip <ip> | remove | reload"),
            new CmdEntry("doom", "", "Console", Rank.CONSOLE, "doom {player}", "[Console/SrA] For the bad admins"),
            new CmdEntry("consolesay", "csay", "Console", Rank.CONSOLE, "consolesay ", "[Console/SA] Send formatted chat over SSH"),
            new CmdEntry("plugincontrol", "plc", "Console", Rank.CONSOLE, "plugincontrol list", "[Console/SrA] Manage plugins: enable | disable | reload | list"),
            new CmdEntry("rankconfig", "rankconf, rankcfg", "Console", Rank.CONSOLE, "rankconfig list", "[Console/SrA] Configure custom ranks"),
            new CmdEntry("sshtotp", "", "Console", Rank.CONSOLE, "sshtotp ", "[Console/SrA] Generate SSH TOTP secret + QR"),
            new CmdEntry("stop", "", "Console", Rank.CONSOLE, "stop", "[Console/SA] Kick everyone and stop the server"),
            new CmdEntry("wipeuserdata", "", "Console", Rank.CONSOLE, "wipeuserdata", "[Console/SrA] Remove Essentials playerdata")
    );

    private TfmCommands() {
    }

    public static List<CmdEntry> filter(String query, String category, String rankFilter) {
        List<CmdEntry> out = new ArrayList<>();
        for (CmdEntry e : ALL) {
            if (e.matches(query, category, rankFilter) && !ServerCommands.hidden(e)) out.add(e);
        }
        return out;
    }
}
