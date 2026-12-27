package tfmadminpanel;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What each argument of TotalFreedom's commands takes, checked against the source of TotalFreedomMod and
 * Sundries. The server's own suggestions list every entity, player or word that remotely fits; with this only
 * what the command accepts at that spot is offered.
 */
final class CommandArgs {
    enum Kind {
        PLAYER,
        /** Only the server knows: worlds, titles, homes. Remembered for the next time. */
        LIVE,
        /** Only the server knows, and it changes all the time: banned players, open reports. */
        FRESH,
        /** A name that doesn't exist yet. */
        NEW,
        TEXT, REASON,
        MOB, ENTITY, UNBLOCKED, BLOCKED, GLOBAL, CHUNK,
        BLOCK, ITEM, EFFECT, SOUND, ENCHANT, HELD, LEVEL,
        X, Y, Z, CHUNK_X, CHUNK_Z
    }

    /**
     * One argument: words, or a kind.
     *
     * @param exact if only these words are accepted here, and not just good examples
     */
    record Token(List<String> words, @Nullable Kind kind, boolean exact) {
        boolean endless() {
            return kind == Kind.TEXT || kind == Kind.REASON;
        }
    }

    private record Command(String name, List<String> flags, List<List<Token>> usages) {
    }

    /**
     * @param tokens what can go here, empty after the last argument
     * @param flags  flags that aren't in the line yet
     * @param before the arguments before this one, without flags
     * @param key    where what the server answers is remembered
     */
    record Spot(List<Token> tokens, List<String> flags, String command, List<String> before, String key) {
        boolean has(Kind kind) {
            return tokens.stream().anyMatch(token -> token.kind() == kind);
        }
    }

    /**
     * Names | flags | usages. In usages, a/b are the only words accepted, {a,b} are examples or have other
     * spellings, and &lt;kind> is one of {@link Kind}.
     */
    private static final String TABLE = """
            moblimiter || limit {50,100,200,500,1000,2000}; block <unblocked>; allow <blocked>; chunk <entity> {1,2,5,10,25,50}; global <entity> {5,10,25,50,100,500}; clearchunk <chunk>; clearglobal <global>; true/false
            spawnmob || <mob> {1,2,3,5,10}
            mobpurge mp || <live> {200,500,1000}; <live> <chunk_x> <chunk_z> {200,500,1000}
            entitywipe ew rd || <live>

            adminchat o ac || <text>
            announce || <text>
            say || <text>
            rawsay || <text>
            consolesay csay || <text>
            chat c fuckofcom || <text>
            gchat || <player> <text>
            gcmd || <player> <new>
            msg tell t w m pm whisper || <player> <text>; Console <text>
            r reply || <text>
            mail email || send <player> <text>; read {1,2,3}; clear {1,2,3}; sendall <text>
            msgtoggle || <player>

            ban gtfo | -s -nrb | <player> <reason>
            tempban tban noob | -s -rb -b | <player> {30s,5m,15m,30m,1h,6h,12h,24h} <reason>
            kick k | -s | <player> <reason>
            banip || <player> <reason>
            banname || <player> <reason>
            unban | -s -r | <fresh>
            unbanip || <fresh>
            baninfo checkban || <fresh>
            banlist || purge
            permban || add <player> <new>; ip <new> <reason>; remove <fresh>; delete <fresh>; reload
            permbanlist pbanlist || {1,2,3}
            stfu mute || <player> <reason>; list/all/purge
            lockup || <player>; off <fresh>; list/all/purge
            freeze fr || <player> {on,off}; on/off/purge
            cage | -s | <player> <block> <block>; purge
            blockcmd blockcommands blockcommand bc bcmd || <player>; -a/purge
            warn || <player> <reason>
            smite || <player> <reason>
            strikes strike || add <player>; remove <player>; clear <player>; purge
            punishmenthistory ph || <player> {1,2,3}; revoke <new>
            report || <player> <reason>; list <fresh> {1,2,3}; handle <fresh>
            findip ips ip || <player>
            alts || player <player>; ip <new>
            premium prem || <player>
            crash fuckup || <player> {PARTICLES,DECIMATOR,SILENT_BUT_DEADLY,METEOR_VILLAGER_CRASH,WORLDLOCK}
            deop || <player>
            doom || <player>
            autoclear || <player>
            autotp || <player>
            shush shdwo || <player>
            orbit || <player>

            cmdspy commandspy cspy || ops/admins/all/off; sound <sound>; regex clear; regex <new>
            signspy sspy || ops/admins/all/off
            bookspy bspy || ops/admins/all/off
            potionspy potspy || ops/admins/all/off
            invis || clear

            ro || <block> {50,25,10,100} <player>
            whohas wh | -clear | <item>
            restrictblock rb || block <block>; remove <live>; on/off/clear
            protectarea protectregion protect || list/clear; create <new>; info <live>; update <live>; delete <live>
            settings toggle set tfset || <setting>; toggle <setting>; set <setting> true/false; set explosives {4,8,12,25}; set nonuke {10,20,30} {50,100,200}
            whitelist || on/off/list/count/addall/purge; add <player>; remove <fresh>
            saconfig || list/clean/reload; info <fresh>; add <player>; remove <fresh>; setrank <fresh> <live>; rekey <fresh> <player>
            myadmin || clearips/clearlogin; clearip <new>; setlogin <text>; display {auto,rank}; display <live>
            manageworld mw worlds tfw tfworlds || time <live> {day,sunset,midnight,sunrise}; weather <live> off/rain/storm; wipe <live>; guest add <live> <player>; guest remove <live> <player>; guest list <live>; guest purge <live>
            plugincontrol plc || list; enable <live>; disable <live>; reload <live>
            rankconfig rankconf rankcfg || list/reload/save; create <new>; edit <live>; delete <live>; setrank <player> <live>; set <live> {name,abbreviation,level,color,determiner,prefix,inherit,addperm,remperm} <live>
            totalfreedommod tfm || reload
            fuckoff || on {25,10,50}; off

            nickname nick || clear <player>; clean/clearall/off; set <player> <text>; <text>
            nicknyan || off; <text>
            tag | -s | set <text>; off/list/clearall; clear <player>
            title titles || list; of <player>; info <live>; grant <player> <live>; revoke <player> <live>; remove <live>; set <live> name/abbreviation/prefix/determiner/color/weight/announce/addperm/remperm <live>
            realname || <fresh>
            rank || <player>
            op || <player>
            opall | -c -s |
            list who | -a -i -f |
            radar || {200,100,50,25}
            enchant || add <enchant> <level>; remove <held>; list/addall/reset
            potion || add <effect> {600,1200,6000,12000,100000} {0,1,2,4,9,255} <player>; remove <effect> <player>; clear <player>; list/clearall
            reaction || toggle sound/title_bar; blacklist add <player>; blacklist remove <fresh>; blacklist list
            creative gmc || <player>; -a
            survival gms || <player>; -a
            adventure gma || <player>; -a
            spectator gmsp || <player>; -a
            gamemode gm || creative/survival/adventure/spectator <player>; creative/survival/adventure/spectator -a

            expel || {20,10,50,100} {5,1,10,100}
            jumppads launchpads jp || on/off/info; mode {normal,both,off}; strength {1,2,3,5,10}
            landmine || {2,3,4,5,6}; list
            mp44 || draw/sling
            trail || {on,off}
            coinflip || heads/tails {10,50,100,500,1000}
            wallet bal balance || <player>
            pay || <player> {10,50,100,500,1000}
            baltop || {1,2,3}
            gravitygun || optin/optout; release <player>
            portalgun || menu; mode any/restrictive

            spawn || <player>
            worldtp wtp tpw tpworld world || <live>
            tp teleport tp2p tpo || <player> <player>
            tphere s tpohere || <player>
            tpoffline otp offlinetp tpoff || <player>
            tppos || <x> <y> <z>
            tpa call tpask || <player>
            tpahere || <player>
            tpacancel || <player>
            tpaccept tpyes || <fresh>
            tpdeny tpno || <fresh>
            tptoggle || <player>
            back return || <player>
            home || <live> <live>
            homes || <player>
            sethome createhome || <live>
            delhome remhome rmhome || <live> <live>
            warp warps || <live>
            setwarp createwarp || <new>
            delwarp remwarp rmwarp || <live>
            kit || <live> <player>
            kits || {1,2,3}
            showkit kitpreview preview kitshow || <live>
            createkit kitcreate createk kc ck || <new>
            delkit remkit rmkit deletekit || <live>
            afk away || <player>
            feed eat || <player>
            heal || <player>
            fly || <player>
            god godmode tgm || <player>
            flyspeed fspeed || {1,2,3,4,5,6,7,8,9,10} <player>
            walkspeed wspeed || {1,2,3,4,5,6,7,8,9,10} <player>
            speed speednt || {1,2,3,4,5,6,7,8,9,10} <player>
            ptime playertime || {day,noon,sunset,midnight,sunrise,reset,get} <player>
            pweather playerweather || {sun,storm,reset,get} <player>
            loom || -a
            vanish v | -s |
            sundries tfs || reload
            """;

    /** /settings names, in the short spelling. Admin mode and lockdown only work from the console. */
    private static final List<String> SETTINGS = List.of("fireplace", "lavaplace", "waterplace", "signplace", "firespread", "fluidspread", "lavadmg",
            "fallingblocks", "fallingsigns", "redstone", "entitywipe", "explosives", "nonuke", "petprotect", "requiremovement", "autoclear", "autotp");

    /** Shown next to an option, by command and the words up to it. */
    private static final Map<String, String> NOTES = Map.ofEntries(
            Map.entry("moblimiter limit", "most mobs in each world"),
            Map.entry("moblimiter block", "stop a mob from spawning"),
            Map.entry("moblimiter allow", "let a blocked mob spawn again"),
            Map.entry("moblimiter chunk", "limit one entity type per chunk"),
            Map.entry("moblimiter global", "limit one entity type on the server"),
            Map.entry("moblimiter clearchunk", "remove a chunk limit"),
            Map.entry("moblimiter clearglobal", "remove a server limit"),
            Map.entry("moblimiter true", "turn the limiter on"),
            Map.entry("moblimiter false", "turn the limiter off"),
            Map.entry("potion add * 600", "30 seconds"),
            Map.entry("potion add * 1200", "1 minute"),
            Map.entry("potion add * 6000", "5 minutes"),
            Map.entry("potion add * 12000", "10 minutes"),
            Map.entry("potion add * 100000", "83 minutes, the most"),
            Map.entry("potion add * * 0", "level 1"),
            Map.entry("potion add * * 1", "level 2"),
            Map.entry("potion add * * 2", "level 3"),
            Map.entry("potion add * * 4", "level 5"),
            Map.entry("potion add * * 9", "level 10"),
            Map.entry("potion add * * 255", "level 256"),
            Map.entry("settings set explosives 4", "radius, the default"),
            Map.entry("settings set explosives 25", "radius, the most"),
            Map.entry("settings set nonuke 10", "range, the default"),
            Map.entry("ro * 50", "radius, the default"),
            Map.entry("ro * 100", "radius, the most"),
            Map.entry("expel 20", "radius, the default"),
            Map.entry("expel * 5", "strength, the default"),
            Map.entry("expel * 100", "strength, the most"),
            Map.entry("fuckoff on 25", "radius, the default"),
            Map.entry("mobpurge * 200", "mobs per tick, the default"));

    private static final Map<String, Command> COMMANDS = new HashMap<>();

    static {
        for (String line : TABLE.split("\n")) {
            if (line.isBlank()) continue;
            String[] parts = line.split("\\|", 3);
            List<String> names = words(parts[0]);
            List<List<Token>> usages = new ArrayList<>();
            for (String usage : parts[2].split(";")) {
                if (!usage.isBlank()) usages.add(words(usage).stream().map(CommandArgs::token).toList());
            }
            Command command = new Command(names.getFirst(), words(parts[1]), usages);
            for (String name : names) COMMANDS.put(name, command);
        }
    }

    private CommandArgs() {
    }

    private static List<String> words(String text) {
        return text.isBlank() ? List.of() : List.of(text.trim().split("\\s+"));
    }

    private static Token token(String text) {
        if (text.equals("<setting>")) return new Token(SETTINGS, null, false);
        String inside = text.substring(1, Math.max(1, text.length() - 1));
        if (text.startsWith("<")) return new Token(List.of(), Kind.valueOf(inside.toUpperCase(Locale.ROOT)), false);
        if (text.startsWith("{")) return new Token(List.of(inside.split(",")), null, false);
        return new Token(List.of(text.split("/")), null, true);
    }

    /**
     * @param line the command up to the cursor
     * @return the argument being typed, or null if the command isn't one of TotalFreedom's
     */
    static @Nullable Spot at(String line) {
        String[] words = (line.startsWith("/") ? line.substring(1) : line).split(" ", -1);
        if (words.length < 2) return null;
        String name = words[0].toLowerCase(Locale.ROOT);
        int colon = name.indexOf(':');
        // /minecraft:tp and such are different commands.
        if (colon >= 0 && !Set.of("totalfreedommod", "sundries").contains(name.substring(0, colon))) return null;
        Command command = COMMANDS.get(name.substring(colon + 1));
        if (command == null) return null;

        Set<String> flags = new LinkedHashSet<>(command.flags());
        List<String> before = new ArrayList<>();
        for (int i = 1; i < words.length - 1; i++) {
            String word = words[i].toLowerCase(Locale.ROOT);
            if (!flags.remove(word)) before.add(word);
        }

        List<List<Token>> usages = command.usages();
        StringBuilder key = new StringBuilder(command.name());
        for (int i = 0; i < before.size(); i++) {
            int at = i;
            String word = before.get(i);
            List<Token> endless = usages.stream().filter(usage -> usage.size() > at && usage.get(at).endless()).map(usage -> usage.get(at)).toList();
            List<List<Token>> exact = usages.stream().filter(usage -> usage.size() > at && usage.get(at).exact() && usage.get(at).words().stream().anyMatch(word::equalsIgnoreCase)).toList();
            if (exact.isEmpty() && !endless.isEmpty()) return new Spot(endless, List.of(), command.name(), before, key.toString());
            // "/freeze on" is the word, not a player called on.
            usages = !exact.isEmpty() ? exact : usages.stream().filter(usage -> usage.size() > at && !usage.get(at).exact()).toList();
            key.append(' ').append(exact.isEmpty() ? "*" : word);
        }
        List<Token> tokens = new ArrayList<>();
        for (List<Token> usage : usages) {
            if (usage.size() > before.size() && !tokens.contains(usage.get(before.size()))) tokens.add(usage.get(before.size()));
        }
        // The duration can be left out.
        if (command.name().equals("tempban") && before.size() == 1) tokens.add(new Token(List.of(), Kind.REASON, false));
        return new Spot(tokens, List.copyOf(flags), command.name(), before, key.toString());
    }

    static @Nullable String note(Spot spot, String option) {
        return NOTES.get(spot.key() + " " + option);
    }
}
