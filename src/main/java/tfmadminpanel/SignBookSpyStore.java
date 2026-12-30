package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tfmadminpanel.compat.LoaderPlatform;
import tfmadminpanel.ui.SignBookOverlay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts SignSpy & BookSpy messages out of main chat into a dedicated, deduped feed
 * while preserving the server's [View] / [Before | After] / [See Edit] / [Read Book]
 * click commands and hover previews.
 */
public final class SignBookSpyStore {
    public enum Kind {
        SIGN,
        BOOK
    }

    public record ServerAction(String label, ClickEvent clickEvent, String hover) {
    }

    public static final class Entry {
        public final Kind kind;
        public final String player;
        /** If the server showed a staff rank. */
        boolean staff;
        public String time;
        public long updatedMs;
        public String summary;
        public String rawText;
        public boolean flagged;
        public String flagReason;
        /** What led to the flag, such as who asked whom for what. */
        public List<String> flagDetail = List.of();
        public int editCount;
        public final List<String> history = new ArrayList<>();
        public final List<ServerAction> actions = new ArrayList<>();
        public String hoverPreview;
        /** Where the sign is, once that's known. */
        public RemoteSign.@Nullable Place where;
        public Translator.@Nullable Result translation;
        /** If it looks like another language, once {@link Translator#worthIt} looked. */
        @Nullable Boolean foreign;

        public Entry(Kind kind, String player, String time, long updatedMs, String summary, String rawText,
                     boolean flagged, String flagReason, List<ServerAction> actions, String hoverPreview) {
            this.kind = kind;
            this.player = player;
            this.time = time;
            this.updatedMs = updatedMs;
            this.summary = summary;
            this.rawText = rawText;
            this.flagged = flagged;
            this.flagReason = flagReason;
            this.editCount = 1;
            this.history.add(summary);
            this.actions.addAll(actions);
            this.hoverPreview = hoverPreview;
        }
    }

    private static final Pattern SIGN_PAT = Pattern.compile(
            "^(?<rank>\\[[^\\]]+\\]\\s+)?([A-Za-z0-9_]{3,16})\\s+edited sign\\s+(.+)$");
    private static final Pattern BOOK_PAT = Pattern.compile(
            "^(?<rank>\\[[^\\]]+\\]\\s+)?([A-Za-z0-9_]{3,16})\\s+(edited|signed) book\\s+(.+)$");
    private static final Pattern SUS_LINK = Pattern.compile(
            "(?:https?://|discord\\.gg|dsc\\.gg|\\.onion\\b|\\.com\\b|\\.net\\b|\\.org\\b|\\.ru\\b|\\.xyz\\b)",
            Pattern.CASE_INSENSITIVE);
    // Both are matched on normalized text, see GroomDetector#normalize.
    private static final Pattern SUS_NSFW = Pattern.compile(
            "\\b(?:nsfw|erp|porn|hentai|nudes?|naked|horny|creampie|cummies|free head|blowjob|handjob|cum|cock|dicks?|penis|vagina|pussy|boobs|tits|nigger|nigga|faggot|kys|kill your ?self)\\b");
    /** Only threats: people also warn each other about doxxing. */
    private static final Pattern SUS_THREAT = Pattern.compile(
            "\\b(?:i will|i can|i am (?:gonna|going to)|we will|gonna|imma) (?:\\w+ ){0,2}(?:dox|ddos|swat)\\b");

    private static final Logger LOGGER = LoggerFactory.getLogger("tfmadminpanel");
    /** Follows whole conversations, so it keeps its state even when the feed is cleared. */
    private static final GroomDetector DETECTOR = new GroomDetector();
    private static final SocialCheck SOCIALS = new SocialCheck();
    private static final ConcernCheck CONCERNS = new ConcernCheck();
    /** Players whose name was flagged already. */
    private static final Set<String> BAD_NAMES = new HashSet<>();

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_ENTRIES = 600;
    private static final long GROUP_WINDOW_MS = 45_000L;

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static int unreadCount = 0;
    private static int unreadFlaggedCount = 0;

    private SignBookSpyStore() {
    }

    public static void register() {
        LoaderPlatform.onClientTick(mc -> {
            SignBookViews.tick(mc);
            RemoteSign.tick(mc);
        });
        // 1) Intercept & optionally hide from main chat (always captures into our feed!)
        LoaderPlatform.onAllowGameMessage((message, overlay) -> {
            if (overlay || message == null) return true;
            Entry captured = tryCapture(message);
            if (captured == null) return true;

            AdminPresets.Data cfg = AdminPresets.get();
            // Only left out of chat while the panel shows it instead.
            boolean shown = !cfg.hideSignBookInChat || !SignBookOverlay.isOnScreen()
                    // If flagged and passthrough is enabled, let it through to main chat so admins don't miss it
                    || captured.flagged && cfg.passthroughFlaggedSignBook;
            // The game only logs what gets to chat.
            if (!shown) LOGGER.info("[System] [CHAT] [{}] {}", captured.kind, message.getString());
            return shown;
        });

        // 2) When shown in main chat, add a distinct [SIGN] / [BOOK] badge so it never blends in
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            String clean = IntelStore.stripNoise(message.getString()).trim();
            Kind kind = detectKind(clean);
            if (kind == null) return message;
            if (clean.startsWith("[SIGN") || clean.startsWith("[BOOK")) return message;

            Entry captured = findCaptured(clean);
            boolean flagged = captured != null && captured.flagged;
            String tag = "[" + kind + (flagged ? " " + captured.flagReason : "") + "] ";
            ChatFormatting color = flagged ? ChatFormatting.RED
                    : (kind == Kind.SIGN ? ChatFormatting.GOLD : ChatFormatting.LIGHT_PURPLE);

            MutableComponent out = Component.literal(tag).withStyle(color, ChatFormatting.BOLD);
            out.append(message);
            return out;
        });
    }

    private static Kind detectKind(String clean) {
        if (clean == null || clean.isEmpty()) return null;
        if (SIGN_PAT.matcher(clean).matches()) return Kind.SIGN;
        if (BOOK_PAT.matcher(clean).matches()) return Kind.BOOK;
        return null;
    }

    private static synchronized Entry tryCapture(Component message) {
        String clean = IntelStore.stripNoise(message.getString()).trim();
        if (clean.isEmpty()) return null;

        Kind kind;
        String player;
        String body;
        // Only staff have a rank in front of their name there.
        boolean staff;

        Matcher sm = SIGN_PAT.matcher(clean);
        if (sm.matches()) {
            kind = Kind.SIGN;
            staff = sm.group("rank") != null;
            player = sm.group(2);
            body = sm.group(3);
        } else {
            Matcher bm = BOOK_PAT.matcher(clean);
            if (bm.matches()) {
                kind = Kind.BOOK;
                staff = bm.group("rank") != null;
                player = bm.group(2);
                body = (bm.group(3).equals("signed") ? "[Signed] " : "") + bm.group(4);
            } else {
                return null;
            }
        }

        // Strip trailing "[View]", "[Before | After]", "[Read Book]", "[See Edit | Read Book]" from summary
        String summary = body
                .replaceAll("\\s*\\[(?:View|Before\\s*\\|\\s*After|Read Book|See Edit\\s*\\|\\s*Read Book)\\]\\s*$", "")
                .trim();

        List<ServerAction> actions = new ArrayList<>();
        StringBuilder hoverBuf = new StringBuilder();
        extractStyles(message, actions, hoverBuf);
        String hoverPreview = hoverBuf.toString().trim();

        long now = System.currentTimeMillis();
        GroomDetector.Verdict verdict = DETECTOR.accept(player, summary, now);
        SocialCheck.Found social = SOCIALS.accept(player, GroomDetector.addedLines(summary), now);
        List<ConcernCheck.Found> concerns = new ArrayList<>(CONCERNS.accept(player, staff, GroomDetector.addedLines(summary), now));
        // Once is enough: the name doesn't change with every sign.
        NameCheck.Verdict name = staff ? null : NameCheck.check(player);
        if (name != null && name.sure() && BAD_NAMES.add(player.toLowerCase(Locale.ROOT))) {
            concerns.add(new ConcernCheck.Found("NAME", player + " has an inappropriate name: " + name.what()));
        }
        String flagReason = findFlagReason(summary, verdict, social, concerns);
        List<String> flagDetail = detail(verdict, social, concerns);
        boolean flagged = flagReason != null;
        String time = LocalTime.now().format(TIME_FMT);
        log(time, kind + (flagged ? " " + flagReason : ""), clean, hoverPreview);

        // Only collapse exact duplicate spam (same player + same text within 10s); append all distinct edits like a chatlog
        if (!ENTRIES.isEmpty()) {
            Entry latest = ENTRIES.getFirst();
            if (latest.kind == kind
                    && latest.player.equalsIgnoreCase(player)
                    && latest.summary.equals(summary)
                    && (now - latest.updatedMs) <= 10_000L) {
                latest.time = time;
                latest.updatedMs = now;
                latest.editCount++;
                if (!actions.isEmpty()) {
                    latest.actions.clear();
                    latest.actions.addAll(actions);
                    // It may be another sign with the same text.
                    latest.where = null;
                    SignBookViews.fetch(latest);
                }
                if (!hoverPreview.isEmpty()) {
                    latest.hoverPreview = hoverPreview;
                }
                if (flagged) {
                    latest.flagged = true;
                    latest.flagReason = flagReason;
                    latest.flagDetail = flagDetail;
                    unreadFlaggedCount++;
                }
                unreadCount++;
                return latest;
            }
        }

        Entry entry = new Entry(kind, player, time, now, summary, clean, flagged, flagReason, actions, hoverPreview);
        entry.staff = staff;
        entry.flagDetail = flagDetail;
        ENTRIES.addFirst(entry);
        while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.removeLast();
        unreadCount++;
        if (flagged) unreadFlaggedCount++;
        SignBookViews.fetch(entry);
        return entry;
    }

    /** The entry whose [View], [Before] or other button this is. */
    static synchronized @Nullable Entry find(ClickEvent event) {
        for (Entry e : ENTRIES) if (e.actions.stream().anyMatch(a -> a.clickEvent().equals(event))) return e;
        return null;
    }

    /** Every sign and book, repeats too, in a file per day. The hover text has what the line itself cuts short. */
    private static void log(String time, String kind, String line, String hover) {
        Path file = LoaderPlatform.configDir().resolve("tfmadminpanel").resolve("signspy").resolve(LocalDate.now() + ".log");
        StringBuilder out = new StringBuilder("[" + time + "] [" + kind + "] " + line.replace("\n", " | ") + "\n");
        if (!hover.isEmpty()) hover.lines().forEach(l -> out.append("    ").append(l).append('\n'));
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, out, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOGGER.warn("Could not write the sign spy log: {}", out, e);
        }
    }

    private static List<String> detail(GroomDetector.Verdict verdict, SocialCheck.@Nullable Found social, List<ConcernCheck.Found> concerns) {
        List<String> out = new ArrayList<>(verdict.detail());
        if (social != null) out.add(social.detail());
        for (ConcernCheck.Found concern : concerns) out.add(concern.detail());
        return out;
    }

    /** The message only has the first words of each page, so a book is checked again once all of it is here. */
    static synchronized void checkPages(Entry entry, List<String> pages) {
        List<String> tags = new ArrayList<>(), details = new ArrayList<>();
        Set<String> known = entry.flagReason == null ? Set.of() : Set.of(entry.flagReason.split("\\+"));
        for (int i = 0; i < pages.size(); i++) {
            for (ConcernCheck.Found found : ConcernCheck.check(entry.staff, List.of(IntelStore.stripNoise(pages.get(i)).replaceAll("\\s+", " ")))) {
                if (known.contains(found.tag()) || tags.contains(found.tag())) continue;
                tags.add(found.tag());
                details.add("Page " + (i + 1) + " " + found.detail());
            }
        }
        if (tags.isEmpty()) return;
        String reason = String.join("+", tags);
        entry.flagReason = entry.flagged ? entry.flagReason + "+" + reason : reason;
        List<String> all = new ArrayList<>(entry.flagDetail);
        all.addAll(details);
        entry.flagDetail = all;
        if (!entry.flagged) unreadFlaggedCount++;
        entry.flagged = true;
        log(LocalTime.now().format(TIME_FMT), "BOOK " + reason, entry.player + "'s book from " + entry.time + ", all pages", String.join("\n", details));
    }

    /** A translation can show what the checks couldn't read. It's judged by itself, outside of the conversations. */
    static synchronized void checkTranslation(Entry entry, String translated) {
        if (entry.flagged) return;
        GroomDetector.Verdict verdict = new GroomDetector().accept(entry.player, translated, System.currentTimeMillis());
        SocialCheck.Found social = SocialCheck.check(List.of(translated));
        List<ConcernCheck.Found> concerns = ConcernCheck.check(entry.staff, List.of(translated));
        String reason = findFlagReason(translated, verdict, social, concerns);
        if (reason == null) return;
        entry.flagged = true;
        entry.flagReason = reason;
        entry.flagDetail = detail(verdict, social, concerns);
    }

    private static String findFlagReason(String summary, GroomDetector.Verdict verdict, SocialCheck.@Nullable Found social, List<ConcernCheck.Found> concerns) {
        // Only what the player wrote: removed lines are often someone else's.
        String text = String.join(" ", GroomDetector.addedLines(summary));
        String normalized = GroomDetector.normalize(text);
        List<String> hits = new ArrayList<>();
        if (verdict.flagged()) hits.add(verdict.reason());
        if (social != null) hits.add(social.tag());
        for (ConcernCheck.Found concern : concerns) hits.add(concern.tag());
        if (SUS_NSFW.matcher(normalized).find()) hits.add("NSFW");
        if (SUS_THREAT.matcher(normalized).find()) hits.add("THREAT");
        if (SUS_LINK.matcher(text).find()) hits.add("LINK");
        if (!IntelStore.extractAllIpsFromLine(text).isEmpty()) hits.add("IP");
        return hits.isEmpty() ? null : String.join("+", hits);
    }

    /** The feed's entry for a message that was just captured. */
    private static synchronized Entry findCaptured(String clean) {
        for (Entry e : ENTRIES) if (e.rawText.equals(clean)) return e;
        return null;
    }

    private static void extractStyles(Component comp, List<ServerAction> actions, StringBuilder hoverBuf) {
        Style style = comp.getStyle();
        if (style != null) {
            String hoverText = "";
            HoverEvent he = style.getHoverEvent();
            if (he instanceof HoverEvent.ShowText st) {
                hoverText = IntelStore.stripNoise(st.value().getString()).trim();
                if (!hoverText.isEmpty() && hoverBuf.indexOf(hoverText) < 0) {
                    if (!hoverBuf.isEmpty()) hoverBuf.append("\n---\n");
                    hoverBuf.append(hoverText);
                }
            }
            ClickEvent ce = style.getClickEvent();
            if (ce != null) {
                String label = IntelStore.stripNoise(comp.getString()).replace("[", "").replace("]", "").trim();
                if (label.isEmpty()) label = "View";
                final ClickEvent fCe = ce;
                if (actions.stream().noneMatch(a -> a.clickEvent().equals(fCe))) {
                    actions.add(new ServerAction(label, fCe, hoverText));
                }
            }
        }
        for (Component sib : comp.getSiblings()) {
            extractStyles(sib, actions, hoverBuf);
        }
    }

    public static synchronized List<Entry> snapshot() {
        return new ArrayList<>(ENTRIES);
    }

    public static synchronized int unreadCount() {
        return unreadCount;
    }

    public static synchronized int unreadFlaggedCount() {
        return unreadFlaggedCount;
    }

    public static synchronized void markRead() {
        unreadCount = 0;
        unreadFlaggedCount = 0;
    }

    public static synchronized void clear() {
        ENTRIES.clear();
        unreadCount = 0;
        unreadFlaggedCount = 0;
    }
}
