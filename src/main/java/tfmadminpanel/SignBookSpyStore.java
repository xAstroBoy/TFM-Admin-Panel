package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import tfmadminpanel.compat.LoaderPlatform;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    public record ServerAction(String label, String command, boolean suggestOnly, String hover) {
    }

    public static final class Entry {
        public final Kind kind;
        public final String player;
        public String time;
        public long updatedMs;
        public String summary;
        public String rawText;
        public boolean flagged;
        public String flagReason;
        public int editCount;
        public final List<String> history = new ArrayList<>();
        public final List<ServerAction> actions = new ArrayList<>();
        public String hoverPreview;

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
            "^(?:\\[[^\\]]+\\]\\s+)?([A-Za-z0-9_]{3,16})\\s+edited sign\\s+(.+)$");
    private static final Pattern BOOK_PAT = Pattern.compile(
            "^(?:\\[[^\\]]+\\]\\s+)?([A-Za-z0-9_]{3,16})\\s+(edited|signed) book\\s+(.+)$");
    private static final Pattern SUS_LINK = Pattern.compile(
            "(?:https?://|discord\\.gg|dsc\\.gg|\\.onion\\b|\\.com\\b|\\.net\\b|\\.org\\b|\\.ru\\b|\\.xyz\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_GROOM_AGE = Pattern.compile(
            "\\b(?:how\\s+old|your\\s+age|ur\\s+age|what\\s+grade|are\\s+you\\s+a\\s+(?:girl|boy|kid|minor)|r\\s+u\\s+a\\s+(?:girl|boy|kid)|u\\s+a\\s+(?:girl|boy)|boy\\s+or\\s+girl|girl\\s+or\\s+boy|a/s/l|asl\\?|(?:i'?m|im|i\\s+am)\\s+(?:[7-9]|1[0-4])\\s*(?:yo|yrs?|years?\\s+old|and\\b|$))\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_PII_LOC = Pattern.compile(
            "\\b(?:where\\s+(?:do\\s+you|r\\s+u|are\\s+you)\\s+(?:live|from)|what\\s+(?:city|state|school)|my\\s+school|send\\s+(?:a\\s+)?pic|face\\s+reveal|what\\s+do\\s+you\\s+look\\s+like|real\\s+name|phone\\s+number|my\\s+number|home\\s+address|hear\\s+your\\s+voice)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_OFFSITE = Pattern.compile(
            "\\b(?:discord|snapchat|snap\\s*me|my\\s*snap|instagram|insta\\b|tiktok|telegram|whatsapp|skype|kik|dm\\s*me|pm\\s*me|add\\s*me\\s*on|voice\\s*chat|call\\s*me)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_EDATE = Pattern.compile(
            "\\b(?:abc\\s+for\\s+(?:a\\s+)?(?:gf|bf|girlfriend|boyfriend)|(?:looking|need|want)\\s+(?:for\\s+)?(?:a\\s+)?(?:gf|bf|girlfriend|boyfriend)|wanna\\s+date|will\\s+you\\s+date|be\\s+my\\s+(?:gf|bf|girlfriend|boyfriend)|e-?date|edating|marry\\s+me|have\\s+a\\s+crush|kiss\\s+me|hug\\s+me|love\\s+you|babygirl|good\\s+girl|good\\s+boy|my\\s+kitten|don'?t\\s+tell\\s+anyone|secret\\s+between\\s+us|come\\s+to\\s+my\\s+room|in\\s+my\\s+bed|alone\\s+with\\s+you)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_NSFW = Pattern.compile(
            "\\b(?:nsfw|erp|porn|hentai|nudes?|naked|horny|moan|creampie|cummies|free\\s+head|blowjob|handjob|cum|cock|pussy|boobs|tits|strip|dox|ddos|swat|nigger|nigga|faggot|kys|kill\\s+yourself)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final java.util.Map<String, java.util.LinkedHashSet<String>> PLAYER_FLAGS = new java.util.HashMap<>();
    private static final java.util.Map<String, Long> PLAYER_FLAG_TIME = new java.util.HashMap<>();
    private static String lastSignPlayer = "";
    private static long lastSignMs = 0L;
    private static int alternatingSignTurns = 0;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_ENTRIES = 120;
    private static final long GROUP_WINDOW_MS = 45_000L;

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static int unreadCount = 0;
    private static int unreadFlaggedCount = 0;

    private SignBookSpyStore() {
    }

    public static void register() {
        // 1) Intercept & optionally hide from main chat (always captures into our feed!)
        LoaderPlatform.onAllowGameMessage((message, overlay) -> {
            if (overlay || message == null) return true;
            Entry captured = tryCapture(message);
            if (captured == null) return true;

            AdminPresets.Data cfg = AdminPresets.get();
            if (!cfg.hideSignBookInChat) {
                return true;
            }
            // If flagged and passthrough is enabled, let it through to main chat so admins don't miss it
            return captured.flagged && cfg.passthroughFlaggedSignBook;
        });

        // 2) When shown in main chat, add a distinct [SIGN] / [BOOK] badge so it never blends in
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            String clean = IntelStore.stripNoise(message.getString()).trim();
            Kind kind = detectKind(clean);
            if (kind == null) return message;
            if (clean.startsWith("[SIGN") || clean.startsWith("[BOOK")) return message;

            boolean flagged = findFlagReason(clean) != null;
            String tag = kind == Kind.SIGN
                    ? (flagged ? "[SIGN!] " : "[SIGN] ")
                    : (flagged ? "[BOOK!] " : "[BOOK] ");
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

        Matcher sm = SIGN_PAT.matcher(clean);
        if (sm.matches()) {
            kind = Kind.SIGN;
            player = sm.group(1);
            body = sm.group(2);
        } else {
            Matcher bm = BOOK_PAT.matcher(clean);
            if (bm.matches()) {
                kind = Kind.BOOK;
                player = bm.group(1);
                body = (bm.group(2).equals("signed") ? "[Signed] " : "") + bm.group(3);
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

        String flagReason = findFlagReason(summary + " " + hoverPreview);
        long now = System.currentTimeMillis();

        // Behavioral detection: 2 players trading signs back-and-forth within 2 minutes ("Sign Chat")
        if (kind == Kind.SIGN) {
            if (!lastSignPlayer.isEmpty() && !lastSignPlayer.equalsIgnoreCase(player) && (now - lastSignMs) <= 120_000L) {
                alternatingSignTurns++;
            } else if ((now - lastSignMs) > 120_000L) {
                alternatingSignTurns = 0;
            }
            lastSignPlayer = player;
            lastSignMs = now;
            if (flagReason == null && alternatingSignTurns >= 2) {
                flagReason = "Sign-Chat";
            }
        }

        // Multi-category red-flag escalation per player (10-minute rolling window)
        if (flagReason != null && !"Sign-Chat".equals(flagReason)) {
            String key = player.toLowerCase(Locale.ROOT);
            Long prevT = PLAYER_FLAG_TIME.get(key);
            if (prevT == null || (now - prevT) > 600_000L) {
                PLAYER_FLAGS.put(key, new java.util.LinkedHashSet<>());
            }
            PLAYER_FLAG_TIME.put(key, now);
            java.util.LinkedHashSet<String> set = PLAYER_FLAGS.computeIfAbsent(key, k -> new java.util.LinkedHashSet<>());
            for (String f : flagReason.split("\\+")) set.add(f.trim());
            if (set.size() >= 2) {
                flagReason = "HIGH:" + String.join("+", set);
            }
        }

        boolean flagged = flagReason != null;
        String time = LocalTime.now().format(TIME_FMT);

        // Smart grouping: collapse rapid consecutive edits by the same player + same kind within 45s
        if (!ENTRIES.isEmpty()) {
            Entry latest = ENTRIES.getFirst();
            if (latest.kind == kind && latest.player.equalsIgnoreCase(player) && (now - latest.updatedMs) <= GROUP_WINDOW_MS) {
                latest.time = time;
                latest.updatedMs = now;
                latest.summary = summary;
                latest.rawText = clean;
                latest.editCount++;
                if (latest.history.isEmpty() || !latest.history.getLast().equals(summary)) {
                    latest.history.add(summary);
                    while (latest.history.size() > 8) latest.history.removeFirst();
                }
                if (!actions.isEmpty()) {
                    latest.actions.clear();
                    latest.actions.addAll(actions);
                }
                if (!hoverPreview.isEmpty()) {
                    latest.hoverPreview = hoverPreview;
                }
                if (flagged) {
                    latest.flagged = true;
                    latest.flagReason = flagReason;
                    unreadFlaggedCount++;
                }
                unreadCount++;
                return latest;
            }
        }

        Entry entry = new Entry(kind, player, time, now, summary, clean, flagged, flagReason, actions, hoverPreview);
        ENTRIES.addFirst(entry);
        while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.removeLast();
        unreadCount++;
        if (flagged) unreadFlaggedCount++;
        return entry;
    }

    private static String findFlagReason(String text) {
        if (text == null || text.isBlank()) return null;
        List<String> hits = new ArrayList<>();
        if (SUS_NSFW.matcher(text).find()) hits.add("NSFW");
        if (SUS_GROOM_AGE.matcher(text).find()) hits.add("AGE/GROOM");
        if (SUS_EDATE.matcher(text).find()) hits.add("E-DATE");
        if (SUS_PII_LOC.matcher(text).find()) hits.add("PII/LOC");
        if (SUS_OFFSITE.matcher(text).find()) hits.add("OFF-SITE");
        if (SUS_LINK.matcher(text).find()) hits.add("LINK");
        if (!IntelStore.extractAllIpsFromLine(text).isEmpty()) hits.add("IP");
        return hits.isEmpty() ? null : String.join("+", hits);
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
            String label = IntelStore.stripNoise(comp.getString()).replace("[", "").replace("]", "").trim();
            if (label.isEmpty()) label = "View";
            if (ce instanceof ClickEvent.RunCommand rc) {
                String cmd = rc.command().trim();
                if (!cmd.isEmpty() && actions.stream().noneMatch(a -> a.command().equals(cmd))) {
                    actions.add(new ServerAction(label, cmd, false, hoverText));
                }
            } else if (ce instanceof ClickEvent.SuggestCommand sc) {
                String cmd = sc.command().trim();
                if (!cmd.isEmpty() && actions.stream().noneMatch(a -> a.command().equals(cmd))) {
                    actions.add(new ServerAction(label, cmd, true, hoverText));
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
