package tfmadminpanel;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Counts who was smitten or warned today and why, because TotalFreedomMod doesn't show how many smites somebody already
 * had. From the third smite on a ban is suggested, and any ban clears the count. Nothing is kept from the days before.
 * It's filled from the punishments shown in chat, from today's game logs the first time, and from every /ph
 * that's opened, which also has the ones given while this player was offline.
 */
public final class PunishmentLog {
    enum Kind {
        SMITE("smite"), WARN("warning"), KICK("kick"), TEMPBAN("tempban"), BAN("ban");

        final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    static final class Entry {
        Kind kind;
        long time;
        String reason = "";
        /** Taken back by hand. Kept, so that /ph doesn't add it again. */
        boolean removed;

        Entry() {
        }

        Entry(Kind kind, long time, String reason) {
            this.kind = kind;
            this.time = time;
            this.reason = reason;
        }
    }

    private static final class Person {
        /** With its capitals, for whoever reads the file. */
        String name = "";
        List<Entry> entries = new ArrayList<>();
    }

    private static final class Saved {
        /** If the game logs from before the counter existed have been read. */
        boolean logsRead;
        Map<String, Person> players = new LinkedHashMap<>();
    }

    /** A punishment and who got it. */
    record Found(String player, Entry entry) {
    }

    /** From this many smites on, a ban is suggested. */
    public static final int LIMIT = 3;
    private static final long REASON_MS = 1_500L;
    /** /ph only has minutes, and the server's clock can be a bit off. */
    private static final long SAME_MS = 90_000L;
    private static final long AGAIN_MS = 20_000L;
    private static final int SHOWN = 8;

    private static final Pattern SMITE = Pattern.compile("^([A-Za-z0-9_]{1,16}) has been a naughty, naughty boy\\.");
    private static final Pattern ACTION = Pattern.compile("^[A-Za-z0-9_]{1,16} - (Warning|Kicking|Temporarily banning|Banning) ([A-Za-z0-9_]{1,16})(?=$|\\.| - | until | for )(.*)$");
    private static final Pattern REASON = Pattern.compile("^Reason: (.+)$");
    private static final Pattern LOG_FILE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})-\\d+\\.log\\.gz");
    private static final Pattern LOG_TIME = Pattern.compile("^\\[(?:\\S+ )?(\\d{2}:\\d{2}:\\d{2})");
    private static final String LOG_CHAT = "[CHAT] ";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Reads chat lines one after another. The reason of a smite or a warning comes in the line after it. */
    static final class Lines {
        private @Nullable Entry waiting;

        /** The punishment in this line, or null. If it's the reason for the last one, it's added to that. */
        @Nullable Found read(String line, long time) {
            Matcher reason = REASON.matcher(line);
            if (reason.find()) {
                if (waiting != null && time - waiting.time <= REASON_MS) waiting.reason = reason.group(1).trim();
                waiting = null;
                return null;
            }
            Matcher smite = SMITE.matcher(line);
            if (smite.find()) return new Found(smite.group(1), waiting = new Entry(Kind.SMITE, time, ""));
            Matcher action = ACTION.matcher(line);
            if (!action.find()) return null;
            Kind kind = switch (action.group(1)) {
                case "Warning" -> Kind.WARN;
                case "Kicking" -> Kind.KICK;
                case "Banning" -> Kind.BAN;
                default -> Kind.TEMPBAN;
            };
            int at = action.group(3).indexOf(" - Reason: ");
            Entry entry = new Entry(kind, time, at < 0 ? "" : action.group(3).substring(at + 11).trim());
            if (kind == Kind.WARN) waiting = entry;
            return new Found(action.group(2), entry);
        }

        boolean waits() {
            return waiting != null;
        }
    }

    private static final Lines CHAT = new Lines();
    private static Saved saved = new Saved();
    /** Null until the game has started, so nothing is written before. */
    private static @Nullable Path file;

    private PunishmentLog() {
    }

    static void register() {
        file = LoaderPlatform.configDir().resolve(TfmAdminPanel.MODID).resolve("punishments.json");
        load();
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            Found found = heard(IntelStore.stripNoise(message.getString()), System.currentTimeMillis());
            if (found == null) return message;
            return switch (found.entry().kind) {
                case SMITE -> message.copy().append(badge(found.player()));
                case WARN -> message.copy().append(warnBadge(found.player()));
                default -> message;
            };
        });
        if (saved.logsRead) return;
        Path logs = LoaderPlatform.configDir().resolveSibling("logs");
        Thread reader = new Thread(() -> importLogs(logs), "TFM punishment log");
        reader.setDaemon(true);
        reader.setPriority(Thread.MIN_PRIORITY);
        reader.start();
    }

    // ---------------------------------------------------------------- collecting

    /** Remembers the punishment in a chat message, if it's about one. */
    static synchronized @Nullable Found heard(String line, long time) {
        boolean reason = CHAT.waits();
        Found found = CHAT.read(line, time);
        if (found != null) person(found.player()).entries.add(found.entry());
        if (found != null || reason && !CHAT.waits()) save();
        return found;
    }

    private static Person person(String name) {
        Person person = saved.players.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new Person());
        person.name = name;
        return person;
    }

    /** Adds what isn't in the list yet. */
    static synchronized void merge(List<Found> found) {
        Set<Entry> matched = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean changed = false;
        long today = today();
        for (Found one : found) {
            Entry entry = one.entry();
            if (entry.time < today) continue;
            Person person = person(one.player());
            Entry known = null;
            for (Entry other : person.entries) {
                if (other.kind != entry.kind || Math.abs(other.time - entry.time) > SAME_MS || matched.contains(other)) continue;
                if (!other.reason.isEmpty() && !entry.reason.isEmpty() && !other.reason.equalsIgnoreCase(entry.reason)) continue;
                known = other;
                break;
            }
            if (known == null) {
                person.entries.add(known = entry);
                changed = true;
            } else if (known.reason.isEmpty() && !entry.reason.isEmpty()) {
                known.reason = entry.reason;
                changed = true;
            }
            if (entry.removed && !known.removed) {
                known.removed = true;
                changed = true;
            }
            matched.add(known);
        }
        if (!changed) return;
        for (Person person : saved.players.values()) person.entries.sort(Comparator.comparingLong(entry -> entry.time));
        save();
    }

    /** One entry of /ph. */
    static @Nullable Found history(String player, String type, long time, String reason, boolean revoked) {
        for (Kind kind : Kind.values()) {
            if (!kind.name().equalsIgnoreCase(type) || !player.matches("[A-Za-z0-9_]{1,16}")) continue;
            Entry entry = new Entry(kind, time, reason.equals("No reason provided.") ? "" : IntelStore.stripNoise(reason));
            entry.removed = revoked;
            return new Found(player, entry);
        }
        return null;
    }

    /** The punishments seen in earlier games today. The logs only have the time of day, so the date comes from the file's name. */
    static void importLogs(Path logs) {
        List<Found> found = new ArrayList<>();
        try (Stream<Path> files = Files.isDirectory(logs) ? Files.list(logs) : Stream.empty()) {
            for (Path log : files.toList()) {
                Matcher name = LOG_FILE.matcher(log.getFileName().toString());
                if (!name.matches()) continue;
                LocalDate day = LocalDate.parse(name.group(1));
                // One from yesterday can go on after midnight.
                if (day.isBefore(LocalDate.now().minusDays(1))) continue;
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(log)), StandardCharsets.UTF_8))) {
                    readLog(reader, day, found);
                } catch (IOException | RuntimeException e) {
                    TfmAdminPanel.LOGGER.warn("Could not read all of {}", log.getFileName(), e);
                }
            }
        } catch (IOException | RuntimeException e) {
            TfmAdminPanel.LOGGER.warn("Could not look for punishments in old logs", e);
            return;
        }
        synchronized (PunishmentLog.class) {
            saved.logsRead = true;
            merge(found);
            save();
        }
    }

    private static void readLog(BufferedReader reader, LocalDate day, List<Found> found) throws IOException {
        Lines lines = new Lines();
        LocalTime last = LocalTime.MIN;
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            Matcher clock = LOG_TIME.matcher(line);
            if (!clock.find()) continue;
            LocalTime time = LocalTime.parse(clock.group(1));
            // Some logs go on after midnight. An hour less can also be the end of summer time.
            if (last.toSecondOfDay() - time.toSecondOfDay() > 3600) day = day.plusDays(1);
            last = time;
            int chat = line.indexOf(LOG_CHAT);
            if (chat < 0) continue;
            long at = day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            Found one = lines.read(IntelStore.stripNoise(line.substring(chat + LOG_CHAT.length())), at);
            if (one != null) found.add(one);
        }
    }

    // ---------------------------------------------------------------- asking

    /** When today started on this computer. */
    private static long today() {
        return LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /** Today's punishments, newest first. */
    private static synchronized List<Entry> entries(@Nullable String player) {
        Person person = player == null ? null : saved.players.get(player.trim().toLowerCase(Locale.ROOT));
        if (person == null) return List.of();
        long since = today();
        List<Entry> out = new ArrayList<>();
        Map<Kind, Entry> before = new EnumMap<>(Kind.class);
        for (Entry entry : person.entries) {
            if (entry.removed || entry.time < since) continue;
            Entry last = before.put(entry.kind, entry);
            if (last == null || !again(last, entry)) out.addFirst(entry);
        }
        return out;
    }

    /** Whether it was only the same punishment given twice, as when a player is hit with a smite tool a few times. */
    private static boolean again(Entry before, Entry entry) {
        return entry.kind == before.kind && entry.time - before.time <= AGAIN_MS
                && (entry.reason.isEmpty() || before.reason.isEmpty() || entry.reason.equalsIgnoreCase(before.reason));
    }

    /** How many there were today since the last ban or tempban, which clears them. */
    private static int count(@Nullable String player, Kind kind) {
        int count = 0;
        for (Entry entry : entries(player)) {
            if (entry.kind == Kind.BAN || entry.kind == Kind.TEMPBAN) break;
            if (entry.kind == kind) count++;
        }
        return count;
    }

    /** How many smites count against the player now. Can be more than {@link #LIMIT} if nobody gave the ban. */
    public static int smites(@Nullable String player) {
        return count(player, Kind.SMITE);
    }

    private static int warnings(@Nullable String player) {
        return count(player, Kind.WARN);
    }

    /** For example "smites 2/3, 1 warning, 1 tempban", or empty. */
    public static String summary(@Nullable String player) {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        int warnings = warnings(player);
        if (warnings > 0) counts.put(Kind.WARN, warnings);
        for (Entry entry : entries(player)) {
            if (entry.kind != Kind.SMITE && entry.kind != Kind.WARN) counts.merge(entry.kind, 1, Integer::sum);
        }
        List<String> parts = new ArrayList<>();
        int smites = smites(player);
        if (smites > 0) parts.add("smites " + smites + "/" + LIMIT);
        counts.forEach((kind, count) -> parts.add(count + " " + kind.label + (count == 1 ? "" : "s")));
        return String.join(", ", parts);
    }

    /** What a smite now would be, such as "(2/3)", or empty if it's the first or a ban is due instead. */
    static String nextMark(String player) {
        int smites = smites(player);
        return smites == 0 || smites >= LIMIT ? "" : "(" + (smites + 1) + "/" + LIMIT + ")";
    }

    /** Today's punishments of the player, one per line. */
    public static Component details(String player) {
        List<Entry> entries = entries(player);
        MutableComponent out = Component.literal(player + " today:").withStyle(ChatFormatting.GOLD);
        long now = System.currentTimeMillis();
        for (Entry entry : entries.subList(0, Math.min(SHOWN, entries.size()))) {
            String ago = PunishmentHistoryStore.formatDuration(Math.max(0, now - entry.time) / 1000);
            out.append(Component.literal("\n" + ago + " ago ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(entry.kind.label).withStyle(entry.kind == Kind.SMITE ? ChatFormatting.YELLOW : ChatFormatting.RED))
                    .append(Component.literal(entry.reason.isEmpty() ? "" : ": " + entry.reason).withStyle(ChatFormatting.WHITE));
        }
        if (entries.size() > SHOWN) out.append(Component.literal("\nand " + (entries.size() - SHOWN) + " older").withStyle(ChatFormatting.GRAY));
        return out;
    }

    /** Goes after the server's smite message. */
    private static Component badge(String player) {
        int count = smites(player);
        boolean over = count >= LIMIT;
        String command = over ? "/noob " + player + " " : "/ph " + player;
        return badge(player, " [Smite " + count + "/" + LIMIT + "]", command, over ? ChatFormatting.RED : count == 1 ? ChatFormatting.GRAY : ChatFormatting.YELLOW);
    }

    /** Goes after the server's message about a warning. */
    private static Component warnBadge(String player) {
        int count = warnings(player);
        return badge(player, " [Warning " + count + "]", "/ph " + player, count == 1 ? ChatFormatting.GRAY : ChatFormatting.YELLOW);
    }

    private static Component badge(String player, String text, String command, ChatFormatting color) {
        MutableComponent hover = Component.empty().append(details(player))
                .append(Component.literal("\nClick for " + command.trim()).withStyle(ChatFormatting.AQUA));
        return Component.literal(text).withStyle(Style.EMPTY
                .withColor(color)
                .withBold(color == ChatFormatting.RED)
                .withClickEvent(new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(hover)));
    }

    /** If the player has smites or warnings that {@link #clear} would take off. */
    public static boolean counted(@Nullable String player) {
        return smites(player) > 0 || warnings(player) > 0;
    }

    /** Sets the player's smites and warnings back to none. The server's own list stays as it is. */
    public static synchronized boolean clear(String player) {
        if (!counted(player)) return false;
        for (Entry entry : saved.players.get(player.trim().toLowerCase(Locale.ROOT)).entries) {
            if (entry.kind == Kind.SMITE || entry.kind == Kind.WARN) entry.removed = true;
        }
        save();
        return true;
    }

    /** Takes back the last smite, for one that was a mistake or a joke. */
    public static synchronized boolean forgetSmite(String player) {
        Person person = saved.players.get(player.trim().toLowerCase(Locale.ROOT));
        if (person == null) return false;
        Entry last = null;
        for (Entry entry : person.entries.reversed()) {
            if (entry.kind != Kind.SMITE || entry.removed) continue;
            if (last != null && !again(entry, last)) break;
            entry.removed = true;
            last = entry;
        }
        if (last != null) save();
        return last != null;
    }

    // ---------------------------------------------------------------- file

    private static synchronized void load() {
        if (file == null || !Files.isRegularFile(file)) return;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Saved read = GSON.fromJson(reader, Saved.class);
            if (read == null || read.players == null) throw new IOException("The file is empty");
            read.players.values().removeIf(person -> person == null || person.entries == null);
            for (Person person : read.players.values()) {
                person.entries.removeIf(entry -> entry == null || entry.kind == null);
                for (Entry entry : person.entries) if (entry.reason == null) entry.reason = "";
            }
            saved = read;
            save(); // without the days before
        } catch (IOException | RuntimeException e) {
            TfmAdminPanel.LOGGER.warn("Could not load punishments.json, keeping it as punishments-broken.json", e);
            try {
                Files.copy(file, file.resolveSibling("punishments-broken.json"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException copy) {
                TfmAdminPanel.LOGGER.warn("Could not copy punishments.json", copy);
            }
        }
    }

    private static synchronized void save() {
        if (file == null) return;
        long today = today();
        saved.players.values().removeIf(person -> {
            person.entries.removeIf(entry -> entry.time < today);
            return person.entries.isEmpty();
        });
        try {
            Files.createDirectories(file.getParent());
            // Written next to it first, so a crash can't leave half a list.
            Path fresh = file.resolveSibling("punishments.json.tmp");
            Files.writeString(fresh, GSON.toJson(saved), StandardCharsets.UTF_8);
            Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            TfmAdminPanel.LOGGER.warn("Could not save punishments.json", e);
        }
    }
}
