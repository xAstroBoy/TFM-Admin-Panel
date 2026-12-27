package tfmadminpanel;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * What can be typed at each spot of a command, so it can be suggested without asking the server first.
 * Starts with TotalFreedomMod's own options and remembers whatever the server answers, for every plugin.
 *
 * <p>Spots are keyed by the words before them, such as {@code server|title grant *}. Words that aren't known
 * options become {@code *}, so names, reasons and messages never end up in the saved file.
 */
final class ArgOptions {
    private static final int MAX_SPOTS = 400;
    private static final int MAX_OPTIONS = 3000;
    private static final int MAX_WORDS = 12;
    private static final long SAVE_EVERY_MS = 15_000L;
    private static final Pattern IP = Pattern.compile("(?:\\d{1,3}|\\*)(?:\\.(?:\\d{1,3}|\\*)){3}");
    private static final Gson GSON = new Gson();

    static final class Spot {
        /** If player names go here. The names themselves aren't kept. */
        boolean players;
        List<String> options = new ArrayList<>();
    }

    /** Options TotalFreedomMod's server side fills in; its subcommands and flags are known to the game already. */
    private static final Map<String, List<String>> BUILT_IN = new HashMap<>();
    /** Spot of the first word of a reason, and of a duration, by command. */
    private static final Map<String, Integer> REASON_AT = new HashMap<>();

    static {
        List<String> spy = List.of("ops", "admins", "all", "off");
        for (String command : List.of("cmdspy", "signspy", "bookspy", "potionspy")) builtIn(command, "", spy);
        List<String> settings = List.of("FIRE_PLACE", "LAVA_PLACE", "SIGN_PLACE", "WATER_PLACE", "FIRE_SPREAD", "FLUID_SPREAD", "LAVA_DAMAGE",
                "FALLING_BLOCKS", "FALLING_SIGNS", "REDSTONE", "ADMIN_MODE", "LOCKDOWN", "ENTITY_WIPE", "EXPLOSIVES", "NO_NUKE", "PET_PROTECT",
                "REQUIRE_MOVEMENT", "AUTOCLEAR", "AUTOTP");
        for (String sub : List.of("", " toggle", " set")) builtIn("settings", sub, settings);
        builtIn("coinflip", "", List.of("heads", "tails"));
        builtIn("myadmin", " display", List.of("auto", "rank"));
        builtIn("tempban", " *", List.of("30s", "5m", "15m", "30m", "1h", "6h", "12h", "24h"));
        for (TfmCommands.CmdEntry entry : TfmCommands.ALL) {
            String[] words = entry.usage().trim().split("\\s+");
            for (int i = 1; i < words.length; i++) {
                if (words[i].equals("{reason}")) for (String name : names(words[0])) REASON_AT.put(name, i);
            }
        }
    }

    private static @Nullable Map<String, Spot> learned;
    private static boolean dirty;
    private static long lastSave;

    private ArgOptions() {
    }

    /** The command and its aliases. */
    private static Set<String> names(String command) {
        Set<String> out = new LinkedHashSet<>(List.of(command));
        for (TfmCommands.CmdEntry entry : TfmCommands.ALL) {
            if (!entry.name().equals(command)) continue;
            for (String alias : entry.aliases().split("\\s*,\\s*")) if (!alias.isBlank()) out.add(alias.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static void builtIn(String command, String before, List<String> options) {
        for (String name : names(command)) BUILT_IN.put(name + before, options);
    }

    // ---------------------------------------------------------------- spots

    /**
     * @param line     the command up to the cursor
     * @param literals where the words start that the command itself defines, such as subcommands
     * @return the spot being typed at, or null if it's too deep to be useful
     */
    static @Nullable String spot(String server, String line, Set<Integer> literals) {
        int at = line.startsWith("/") ? 1 : 0;
        String[] words = line.substring(at).split(" ", -1);
        if (words.length < 2 || words.length > MAX_WORDS) return null;
        String command = words[0].toLowerCase(Locale.ROOT);
        StringBuilder key = new StringBuilder(server).append('|').append(command.substring(command.indexOf(':') + 1));
        at += words[0].length() + 1;
        for (int i = 1; i < words.length - 1; i++) {
            String word = words[i];
            boolean literal = literals.contains(at);
            at += word.length() + 1;
            if (literal && word.startsWith("-")) continue; // the same things follow with or without a flag
            boolean known = literal || options(key.toString()).stream().anyMatch(word::equalsIgnoreCase);
            key.append(' ').append(known ? word.toLowerCase(Locale.ROOT) : "*");
        }
        return key.toString();
    }

    private static List<String> options(String spot) {
        Spot known = learned().get(spot);
        if (known != null && !known.options.isEmpty()) return known.options;
        return BUILT_IN.getOrDefault(spot.substring(spot.indexOf('|') + 1), List.of());
    }

    /** Options for a spot that match what's typed. */
    static List<String> matching(String spot, String typed) {
        List<String> out = new ArrayList<>();
        for (String option : options(spot)) if (matches(option, typed)) out.add(option);
        return out;
    }

    /** At the start, or at the start of a part: "sto" finds minecraft:stone. */
    static boolean matches(String option, String typed) {
        String o = option.toLowerCase(Locale.ROOT), t = typed.toLowerCase(Locale.ROOT);
        for (int at = o.indexOf(t); at >= 0 && at < o.length(); at = o.indexOf(t, at + 1)) {
            if (at == 0 || ":_./".indexOf(o.charAt(at - 1)) >= 0) return true;
        }
        return t.isEmpty();
    }

    /** If the server has answered here before. */
    static boolean known(String spot) {
        return learned().containsKey(spot);
    }

    static boolean takesPlayers(String spot) {
        Spot known = learned().get(spot);
        return known != null && known.players;
    }

    /** Where the reason starts in the line, or -1 if one isn't being typed. */
    static int reasonStart(String line) {
        int at = line.startsWith("/") ? 1 : 0;
        String[] words = line.substring(at).split(" ", -1);
        String command = words[0].toLowerCase(Locale.ROOT);
        int reason = REASON_AT.getOrDefault(command.substring(command.indexOf(':') + 1), -1);
        if (reason < 0) return -1;
        at += words[0].length() + 1;
        int index = 0;
        for (int i = 1; i < words.length; i++) {
            if (!words[i].startsWith("-")) {
                if (++index == reason) return at;
                // The duration can be left out, as in /noob -rb name grief.
                boolean timed = reason == 3 && index == 2;
                if (timed && !words[i].isEmpty() && !Character.isDigit(words[i].charAt(0))) return at;
            }
            at += words[i].length() + 1;
        }
        return -1;
    }

    // ---------------------------------------------------------------- learning

    /**
     * @param start   where the word being typed starts
     * @param players lower-case names of known players
     */
    static void learn(String spot, String typed, int start, Suggestions answer, Set<String> players) {
        if (!answer.isEmpty() && answer.getRange().getStart() != start) return;
        boolean sawPlayer = false;
        Set<String> fresh = new LinkedHashSet<>();
        for (Suggestion suggestion : answer.getList()) {
            String text = suggestion.getText();
            // CoreProtect's u:name
            String name = text.substring(text.indexOf(':') + 1).toLowerCase(Locale.ROOT);
            if (players.contains(name)) sawPlayer = true;
            else if (!IP.matcher(name).matches() && fresh.size() < MAX_OPTIONS) fresh.add(text);
        }
        Spot known = learned().get(spot);
        if (known == null) {
            known = new Spot();
            // Only part of the list, so keep the built-in ones as well.
            if (!typed.isEmpty()) known.options.addAll(options(spot));
            learned().put(spot, known);
            dirty = true;
        }
        List<String> options;
        if (typed.isEmpty()) {
            options = new ArrayList<>(fresh);
        } else {
            sawPlayer |= known.players;
            Set<String> all = new LinkedHashSet<>();
            for (String option : known.options) {
                // The server would have listed these too if they still existed.
                boolean gone = option.regionMatches(true, 0, typed, 0, typed.length()) && !fresh.contains(option);
                if (!gone) all.add(option);
            }
            for (String option : fresh) if (all.size() < MAX_OPTIONS) all.add(option);
            options = new ArrayList<>(all);
        }
        if (known.players == sawPlayer && new HashSet<>(known.options).equals(new HashSet<>(options))) return;
        known.players = sawPlayer;
        known.options = options;
        dirty = true;
    }

    // ---------------------------------------------------------------- file

    private static Path file() {
        return LoaderPlatform.configDir().resolve(TfmAdminPanel.MODID).resolve("suggestions.json");
    }

    private static Map<String, Spot> learned() {
        if (learned != null) return learned;
        learned = new LinkedHashMap<>(64, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Spot> eldest) {
                return size() > MAX_SPOTS;
            }
        };
        try {
            Path path = file();
            if (Files.isRegularFile(path)) {
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    Map<String, Spot> saved = GSON.fromJson(reader, new TypeToken<LinkedHashMap<String, Spot>>() {
                    }.getType());
                    if (saved != null) {
                        saved.forEach((spot, value) -> {
                            if (value != null && value.options != null) learned.put(spot, value);
                        });
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            TfmAdminPanel.LOGGER.warn("Could not load suggestions.json, starting over", e);
        }
        return learned;
    }

    /** Called every client tick; saves now and then if something new was learned. */
    static void tick() {
        long now = System.currentTimeMillis();
        if (!dirty || now - lastSave < SAVE_EVERY_MS) return;
        dirty = false;
        lastSave = now;
        String json = GSON.toJson(learned());
        Path path = file();
        CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(path.getParent());
                Files.writeString(path, json, StandardCharsets.UTF_8);
            } catch (IOException e) {
                TfmAdminPanel.LOGGER.warn("Could not save suggestions.json", e);
            }
        });
    }
}
