package tfmadminpanel;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.mixin.ChatScreenAccessor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Command suggestions without waiting for the server.
 *
 * <p>For plugin commands the game asks the server again on every key press and shows nothing until it
 * answers, which takes seconds when it lags. Player names are in the tab list already and options are in
 * {@link ArgOptions}, so those are offered at once, and the server's answer is merged in when it arrives.
 */
public final class NameSuggester {
    private static final long CACHE_MS = 10_000L;
    /** How long to wait for the server on arguments that might not be a player. */
    private static final long UNSURE_WAIT_MS = 300L;
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern CO_USER = Pattern.compile("(?:u|user|users):", Pattern.CASE_INSENSITIVE);

    /** Commands from other plugins whose first argument is a player. */
    private static final List<String> OTHER_COMMANDS = List.of("msg", "tell", "w", "m", "t", "whisper", "pm", "emsg", "tpa", "tpahere",
            "tp", "teleport", "tphere", "tpaccept", "tpdeny", "ignore", "unignore", "kill", "heal", "feed", "give",
            "burn", "ext", "clear", "gmsp", "god");

    /** Commands of {@link CommandArgs} where it matters what a player was punished for before. */
    private static final Set<String> PUNISHING = Set.of("smite", "warn", "kick", "ban", "tempban", "strikes", "punishmenthistory");

    public record Match(String name, String note) {
    }

    /** @param online who was online, see {@link #onlineNames} */
    private record Cached(Suggestions suggestions, long time, Set<String> online) {
    }

    private static final Map<String, Cached> CACHE = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
            return size() > 64;
        }
    };
    private static @Nullable Map<String, Set<Integer>> playerArgs;

    private NameSuggester() {
    }

    // ---------------------------------------------------------------- matching

    /** Online players matching what was typed, best first: names starting with it, names containing it, nicknames containing it. */
    public static List<Match> matches(String typed) {
        return matches(typed, false);
    }

    /** @param offline if players who left recently are added at the end */
    public static List<Match> matches(String typed, boolean offline) {
        String q = typed.toLowerCase(Locale.ROOT);
        Minecraft mc = Minecraft.getInstance();
        List<List<Match>> ranked = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        Set<String> seen = new HashSet<>();
        if (mc.getConnection() != null) {
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                String name = info.getProfile().name();
                // Some plugins fill the tab list with fake entries.
                if (name == null || !USERNAME.matcher(name).matches() || !seen.add(name.toLowerCase(Locale.ROOT))) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith(q)) {
                    ranked.get(0).add(new Match(name, ""));
                } else if (q.length() >= 2) {
                    if (lower.contains(q)) {
                        ranked.get(1).add(new Match(name, ""));
                        continue;
                    }
                    Component display = info.getTabListDisplayName();
                    String nick = display == null ? "" : IntelStore.stripNoise(display.getString());
                    // Vanished and AFK players have a tag in front, which isn't part of the nickname.
                    if (nick.replace("[V]", "").replace("[AFK]", "").toLowerCase(Locale.ROOT).contains(q)) ranked.get(2).add(new Match(name, nick));
                }
            }
        }
        if (offline && !q.isEmpty()) {
            for (String name : IntelStore.recentPlayers()) {
                if (name.toLowerCase(Locale.ROOT).startsWith(q) && seen.add(name.toLowerCase(Locale.ROOT))) {
                    ranked.get(3).add(new Match(name, "offline"));
                }
            }
        }
        List<Match> out = new ArrayList<>();
        for (List<Match> group : ranked) {
            group.sort(Comparator.comparing(Match::name, String.CASE_INSENSITIVE_ORDER));
            out.addAll(group);
        }
        return out;
    }

    /** If the argument being typed is known to be a player. */
    static boolean expectsPlayer(String input) {
        String[] words = (input.startsWith("/") ? input.substring(1) : input).split(" ", -1);
        String command = words[0].toLowerCase(Locale.ROOT);
        if (ServerCommands.missing(command)) return false;
        command =command.substring(command.indexOf(':') + 1);
        int index = 0;
        for (int i = 1; i < words.length; i++) {
            // Flags such as -s don't count, unless one is being typed right now.
            if (!words[i].startsWith("-") || i == words.length - 1) index++;
        }
        return playerArgs().getOrDefault(command, Set.of()).contains(index);
    }

    private static Map<String, Set<Integer>> playerArgs() {
        if (playerArgs != null) return playerArgs;
        Map<String, Set<Integer>> map = new HashMap<>();
        for (TfmCommands.CmdEntry entry : TfmCommands.ALL) {
            String[] words = entry.usage().trim().split("\\s+");
            for (int i = 1; i < words.length; i++) {
                if (!words[i].equals("{player}")) continue;
                List<String> names = new ArrayList<>(List.of(entry.aliases().split("\\s*,\\s*")));
                names.add(words[0]);
                for (String name : names) {
                    if (!name.isBlank()) map.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new HashSet<>()).add(i);
                }
            }
        }
        for (String name : OTHER_COMMANDS) map.computeIfAbsent(name, k -> new HashSet<>()).add(1);
        playerArgs = map;
        return map;
    }

    // ---------------------------------------------------------------- command suggestions

    /** An answer from a moment ago, or null. Saves asking the server again. */
    public static synchronized @Nullable Suggestions cached(String input) {
        Cached cached = CACHE.get(input);
        if (cached == null) return null;
        // Bots join and leave within seconds, and nobody can teleport to one that's gone.
        if (System.currentTimeMillis() - cached.time() > CACHE_MS || !cached.online().equals(onlineNames())) {
            CACHE.remove(input);
            return null;
        }
        return cached.suggestions();
    }

    private static synchronized void remember(String input, Suggestions suggestions) {
        CACHE.put(input, new Cached(suggestions, System.currentTimeMillis(), onlineNames()));
    }

    /**
     * Never waits: the game shows nothing at all, not even subcommands it knows, until every part has answered.
     *
     * @param context the command up to the cursor
     * @param server  the server's pending answer, which is added once it's there
     */
    public static CompletableFuture<Suggestions> complete(CommandContext<?> context, CompletableFuture<Suggestions> server) {
        String input = context.getInput();
        int start = input.lastIndexOf(' ') + 1;
        if (start == 0) return server;
        String word = input.substring(start);
        int inner = innerCommand(input);
        CommandArgs.Spot args = args(input);
        if (args != null) return completeKnown(input, args, server);
        String spot = inner > 0 ? null : ArgOptions.spot(serverName(), input, literals(context));
        // Only the first argument of a command nobody knows. WorldEdit's // commands don't take players.
        boolean guess = inner == 0 && !word.isEmpty() && !word.contains(":") && !input.startsWith("//") && input.indexOf(' ') == start - 1
                && (spot == null || !ArgOptions.known(spot));

        Suggestions local = local(context, inner, spot,false);
        server.whenComplete((answer, error) -> {
            if (error != null || answer == null) return; // replaced by a newer request
            if (spot != null) ArgOptions.learn(spot, word, start, answer, knownPlayers());
            // Built again, without what the server just showed to be out of date.
            Suggestions merged = merge(input, answer, local(context, inner, spot,false));
            Suggestions shown = cached(input);
            remember(input, merged);
            if (!texts(merged).equals(texts(shown == null ? local : shown))) Minecraft.getInstance().execute(() -> refresh(input));
        });
        if (guess) {
            // Might be a player. Given a moment first, so a quick server isn't preceded by wrong names.
            CompletableFuture.delayedExecutor(UNSURE_WAIT_MS, TimeUnit.MILLISECONDS, Minecraft.getInstance()).execute(() -> {
                if (server.isDone()) return;
                Suggestions guessed = local(context, inner, spot,true);
                if (texts(guessed).equals(texts(local))) return;
                remember(input, guessed);
                refresh(input);
            });
        }
        return CompletableFuture.completedFuture(local);
    }

    /** The argument being typed, if it belongs to one of TotalFreedom's commands on their server. */
    private static CommandArgs.@Nullable Spot args(String input) {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        if (server == null || !ExpelGuard.isTotalFreedom(server.ip)) return null;
        int inner = innerCommand(input);
        return CommandArgs.at(inner > 0 ? input.substring(inner) : input);
    }

    /** For {@link CommandArgs}: its options are there at once, and what the server answers is added to them. */
    private static CompletableFuture<Suggestions> completeKnown(String input, CommandArgs.Spot args, CompletableFuture<Suggestions> server) {
        int start = input.lastIndexOf(' ') + 1;
        Suggestions local = known(input, args, null);
        server.whenComplete((answer, error) -> {
            if (error != null || answer == null) return; // replaced by a newer request
            if (args.has(CommandArgs.Kind.LIVE)) ArgOptions.learn(serverName() + "|=" + args.key(), input.substring(start), start, answer, knownPlayers());
            Suggestions all = known(input, args, answer);
            Suggestions shown = cached(input);
            remember(input, all);
            if (!texts(all).equals(texts(shown == null ? local : shown))) Minecraft.getInstance().execute(() -> refresh(input));
        });
        return CompletableFuture.completedFuture(local);
    }

    /**
     * The last word on what's shown, after the game has collected everything. Numbers and true or false never
     * get to {@link #complete}, and the game sorts by name what comes from more than one place.
     *
     * @param input the text up to the cursor
     */
    public static CompletableFuture<Suggestions> finish(String input, CompletableFuture<Suggestions> game) {
        if (!input.startsWith("/") || input.indexOf(' ') < 0) return game;
        CommandArgs.Spot args = args(input);
        return args == null ? game : game.thenApply(found -> known(input, args, found));
    }

    /**
     * If something the server suggests is left out. The server decides, so this is only what it offers without a look at
     * the command: names where no player goes, selectors, and true next to on.
     *
     * @param typed  the word so far, in lower case
     * @param online names of players in lower case
     * @param have   if the mod has options of its own here
     */
    static boolean junk(CommandArgs.Spot args, String text, String typed, Set<String> online, boolean have) {
        if (args.refused(text)) return true;
        boolean player = args.has(CommandArgs.Kind.PLAYER);
        if (text.startsWith("@")) return !player || !typed.startsWith("@");
        if (args.has(CommandArgs.Kind.LIVE) || args.has(CommandArgs.Kind.FRESH)) return false;
        // Offered next to on and off, which mean the same.
        if (text.equals("true") || text.equals("false")) return true;
        if (text.startsWith("-") && !typed.startsWith("-") && !args.before().isEmpty()) return true;
        // After the last argument the mod knows of there's nothing to compare with.
        if (args.tokens().isEmpty()) return false;
        if (online.contains(text.toLowerCase(Locale.ROOT))) return !player && !args.has(CommandArgs.Kind.ADMIN);
        // Mobs, blocks and such come from the game itself. The server lists those that the command refuses, too.
        if (have && args.tokens().stream().anyMatch(token -> token.kind() != null && token.kind().compareTo(CommandArgs.Kind.MOB) >= 0)) return true;
        return !text.toLowerCase(Locale.ROOT).contains(typed);
    }

    /** What fits an argument of {@link CommandArgs}, best first. */
    private static Suggestions known(String input, CommandArgs.Spot args, @Nullable Suggestions found) {
        int inner = innerCommand(input);
        ServerCommands.Here here = ServerCommands.at(inner > 0 ? input.substring(inner) : input);
        int start = input.lastIndexOf(' ') + 1;
        String word = input.substring(start);
        String lower = word.toLowerCase(Locale.ROOT);
        StringRange range = StringRange.between(start, input.length());
        Map<String, Suggestion> out = new LinkedHashMap<>();
        boolean words = !args.tokens().isEmpty();
        for (CommandArgs.Token token : args.tokens()) {
            words &= token.exact();
            if (token.console()) continue;
            for (String option : token.words()) {
                // Only subcommands can go here, and the server has none of that name, or not for this rank.
                if (token.exact() && here != null && !here.args() && !here.words().contains(option.toLowerCase(Locale.ROOT))) continue;
                if (option.toLowerCase(Locale.ROOT).startsWith(lower)) add(out, range, option, CommandArgs.note(args, option));
            }
            if (token.kind() == null) continue;
            switch (token.kind()) {
                case PLAYER -> {
                    for (Match match : matches(word)) add(out, range, match.name(), record(args, match));
                }
                case OFFLINE -> {
                    Set<String> online = onlineNames();
                    for (String name : IntelStore.recentPlayers()) {
                        String known = name.toLowerCase(Locale.ROOT);
                        if (known.startsWith(lower) && !online.contains(known)) add(out, range, name, "offline");
                    }
                }
                case TEXT, REASON -> {
                    // A name in a sentence, once it's clear that it is one.
                    if (word.length() >= 3) {
                        for (Match match : matches(word)) if (match.name().toLowerCase(Locale.ROOT).startsWith(lower)) add(out, range, match.name(), match.note());
                    }
                }
                case LIVE -> {
                    for (String option : ArgOptions.matching(serverName() + "|=" + args.key(), word)) add(out, range, option, null);
                }
                default -> ArgValues.matching(token.kind(), args.before(), word).forEach((value, note) -> add(out, range, value, note));
            }
        }
        if (word.startsWith("-") || word.isEmpty() && args.before().isEmpty()) {
            for (String flag : args.flags()) if (flag.startsWith(lower)) add(out, range, flag, CommandArgs.note(args, flag));
        }
        // Subcommands that are newer than the table. Flags only where the mod offers them as well.
        if (here != null) {
            for (String option : here.words()) {
                if (option.startsWith(lower) && !args.refused(option) && (!option.startsWith("-") || word.startsWith("-") || word.isEmpty() && args.before().isEmpty())) {
                    add(out, range, option, CommandArgs.note(args, option));
                }
            }
        }
        if (found != null && found.getRange().equals(range) && (here != null || !args.tokens().isEmpty())) {
            Set<String> online = onlineNames();
            boolean have = !out.isEmpty();
            for (Suggestion suggestion : found.getList()) {
                if (!junk(args, suggestion.getText(), lower, online, have)) out.putIfAbsent(suggestion.getText(), suggestion);
            }
        }
        // A name typed where a word has to come first, as in /reaction blacklist name: the word is put in front.
        if (out.isEmpty() && words && word.length() >= 2) {
            for (Match match : matches(word)) {
                for (String lead : args.leads()) add(out, range, lead + " " + match.name(), match.note());
            }
        }
        out.values().removeIf(suggestion -> suggestion.getText().equalsIgnoreCase(word));
        Suggestions suggestions = new Suggestions(range, new ArrayList<>(out.values()));
        return args.has(CommandArgs.Kind.REASON) ? withReasons(input, suggestions) : suggestions;
    }

    private static void add(Map<String, Suggestion> out, StringRange range, String text, @Nullable String note) {
        out.putIfAbsent(text, note == null || note.isEmpty() ? new Suggestion(range, text) : new Suggestion(range, text, Component.literal(note)));
    }

    /** Everything that can be suggested without the server. */
    private static Suggestions local(CommandContext<?> context, int inner, @Nullable String spot, boolean guessPlayer) {
        String input = context.getInput();
        int start = input.lastIndexOf(' ') + 1;
        String word = input.substring(start);
        String line = inner > 0 ? "/" + input.substring(inner) : input;
        StringRange range = StringRange.between(start, input.length());
        List<Suggestion> out = new ArrayList<>();
        if (inner > 0 && start == inner) {
            if (input.toLowerCase(Locale.ROOT).startsWith("/protect")) {
                if ("list".startsWith(word.toLowerCase(Locale.ROOT))) out.add(new Suggestion(range, "list", Component.literal("the commands of this area")));
                if ("remove".startsWith(word.toLowerCase(Locale.ROOT))) out.add(new Suggestion(range, "remove", Component.literal(
                        input.toLowerCase(Locale.ROOT).contains(" blocked-cmds ") ? "and the command" : "and its number in the list")));
            }
            for (String command : commandNames(context)) if (command.startsWith(word.toLowerCase(Locale.ROOT))) out.add(new Suggestion(range, command));
        }
        if (spot != null) for (String option : ArgOptions.matching(spot, word)) out.add(new Suggestion(range, option));

        // CoreProtect: u:name and u:name,name
        boolean coUser = CO_USER.matcher(word).lookingAt();
        String before = coUser ? word.substring(0, Math.max(word.lastIndexOf(':'), word.lastIndexOf(',')) + 1) : "";
        if (guessPlayer || coUser || !word.contains(":") && (expectsPlayer(line) || spot != null && ArgOptions.takesPlayers(spot))) {
            for (Match match : matches(word.substring(before.length()))) {
                String text = before + match.name();
                out.add(match.note().isEmpty() ? new Suggestion(range, text) : new Suggestion(range, text, Component.literal(match.note())));
            }
        }
        return withReasons(input, new Suggestions(range, out));
    }

    /** Adds the rules and saved reasons if a reason is being typed. They replace all of it, not just the last word. */
    private static Suggestions withReasons(String input, Suggestions suggestions) {
        int inner = innerCommand(input);
        String line = inner > 0 ? "/" + input.substring(inner) : input;
        int reasonAt = ArgOptions.reasonStart(line);
        if (reasonAt < 0) return suggestions;
        if (inner > 0) reasonAt += inner - 1;
        StringRange reasonRange = StringRange.between(reasonAt, input.length());
        return merge(input, suggestions, new Suggestions(reasonRange, reasons(line, input.substring(reasonAt), reasonRange)));
    }

    /**
     * @param line   the command, which says what kind of reason fits
     * @param reason what's typed of the reason so far
     */
    static List<Suggestion> reasons(String line, String reason, StringRange range) {
        String typed = reason.toLowerCase(Locale.ROOT);
        String[] words = (line.startsWith("/") ? line.substring(1) : line).split(" ");
        String command = words[0].toLowerCase(Locale.ROOT);
        command = command.substring(command.indexOf(':') + 1);
        boolean smite = command.equals("smite");
        List<AdminPresets.PolicyReason> fitting = new ArrayList<>();
        if (smite || command.equals("warn")) fitting.addAll(AdminPresets.SMITE_REASONS);
        fitting.addAll(AdminPresets.POLICY_REASONS);

        List<Suggestion> out = new ArrayList<>();
        for (AdminPresets.PolicyReason rule : fitting) {
            String text = rule.reasonText();
            if (rule.matches(typed) && !text.equalsIgnoreCase(typed.strip())) out.add(new Suggestion(range, text, Component.literal(rule.shortLabel())));
        }
        for (String own : AdminPresets.get().reasons) {
            if (own.toLowerCase(Locale.ROOT).contains(typed) && !own.equalsIgnoreCase(typed)) out.add(new Suggestion(range, own));
        }
        // Which smite it is, once there's a reason to put it after.
        String mark = smite && words.length > 1 && typed.strip().length() >= 3 && !typed.strip().endsWith(")") ? PunishmentLog.nextMark(words[1]) : "";
        if (!mark.isEmpty()) out.add(new Suggestion(range, reason.strip() + " " + mark, Component.literal("had " + PunishmentLog.summary(words[1]))));
        return out;
    }

    /** What an admin should know about a player before choosing a punishment. */
    private static String record(CommandArgs.Spot args, Match match) {
        String record = PUNISHING.contains(args.command()) ? PunishmentLog.summary(match.name()) : "";
        return record.isEmpty() ? match.note() : match.note().isEmpty() ? record : match.note() + ", " + record;
    }

    /** Flags of /protectarea that take a command, or list and remove. */
    private static final Set<String> AREA_COMMANDS = Set.of("command-on-entry", "command-on-exit", "blocked-cmds");

    /** Where the command starts that another one runs, as in /gcmd player command, or 0. */
    static int innerCommand(String input) {
        int at = input.startsWith("/") ? 1 : 0;
        String[] words = input.substring(at).split(" ", -1);
        String command = words[0].toLowerCase(Locale.ROOT);
        int skip = switch (command.substring(command.indexOf(':') + 1)) {
            case "wildcard", "powertool", "pt" -> 1;
            case "gcmd", "sudo" -> 2;
            // /protectarea flag area command-on-entry command
            case "protectarea", "protectregion", "protect" -> words.length > 4 && words[1].equalsIgnoreCase("flag")
                    && AREA_COMMANDS.contains(words[3].toLowerCase(Locale.ROOT)) ? 4 : 0;
            default -> 0;
        };
        if (skip == 0 || words.length <= skip) return 0;
        for (int i = 0; i < skip; i++) at += words[i].length() + 1;
        return at;
    }

    private static List<String> commandNames(CommandContext<?> context) {
        List<String> out = new ArrayList<>();
        for (CommandNode<?> node : context.getRootNode().getChildren()) {
            if (!node.getName().contains(":")) out.add(node.getName());
        }
        return out;
    }

    /** Where the words start that the command tree names, such as subcommands. */
    private static Set<Integer> literals(CommandContext<?> context) {
        Set<Integer> out = new HashSet<>();
        for (CommandContext<?> part = context; part != null; part = part.getChild()) {
            for (ParsedCommandNode<?> node : part.getNodes()) {
                if (node.getNode() instanceof LiteralCommandNode<?>) out.add(node.getRange().getStart());
            }
        }
        return out;
    }

    private static String serverName() {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        return server == null ? "local" : server.ip.toLowerCase(Locale.ROOT);
    }

    private static Set<String> onlineNames() {
        Set<String> out = new HashSet<>();
        if (Minecraft.getInstance().getConnection() != null) {
            for (PlayerInfo info : Minecraft.getInstance().getConnection().getOnlinePlayers()) out.add(info.getProfile().name().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static Set<String> knownPlayers() {
        Set<String> out = onlineNames();
        for (String name : IntelStore.recentPlayers()) out.add(name.toLowerCase(Locale.ROOT));
        return out;
    }

    private static Set<String> texts(Suggestions suggestions) {
        Set<String> out = new HashSet<>();
        for (Suggestion s : suggestions.getList()) out.add(s.getText());
        return out;
    }

    /** Ours first, so the list doesn't jump around, then whatever else the server knows. */
    static Suggestions merge(String input, Suggestions server, Suggestions local) {
        if (server.isEmpty()) return local;
        if (local.isEmpty()) return server;
        if (!server.getRange().equals(local.getRange())) return Suggestions.merge(input, List.of(server, local));
        // The server's version of the same text may have a tooltip.
        Map<String, Suggestion> all = new LinkedHashMap<>();
        for (Suggestion s : local.getList()) all.put(s.getText(), s);
        for (Suggestion s : server.getList()) all.put(s.getText(), s);
        return new Suggestions(local.getRange(), new ArrayList<>(all.values()));
    }

    /** What was typed when Tab found nothing to show yet. The list opens once there is something. */
    private static @Nullable String tabbed;

    public static void tabPressed(String typed) {
        tabbed = typed;
    }

    /** If Tab is still waiting for suggestions to this text. Counts once, and typing on cancels it. */
    public static boolean takeTab(String typed) {
        boolean waiting = typed.equals(tabbed);
        tabbed = null;
        return waiting;
    }

    /** Shows a late answer, if the player is still at the same spot. */
    private static void refresh(String input) {
        if (!(Minecraft.getInstance().gui.screen() instanceof ChatScreen chat)) return;
        ChatScreenAccessor access = (ChatScreenAccessor) chat;
        EditBox box = access.tfm$input();
        CommandSuggestions suggestions = access.tfm$suggestions();
        if (box == null || suggestions == null || !box.getValue().substring(0, box.getCursorPosition()).equals(input)) return;
        boolean open = suggestions.isVisible();
        suggestions.updateCommandInfo();
        if (open && !suggestions.isVisible()) suggestions.showSuggestions(false);
    }
}
