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
    private static final Pattern SUS_SOCIAL = Pattern.compile(
            "\\b(?:discord|snapchat|snap\\s*me|my\\s*snap|instagram|insta\\b|tiktok|telegram|whatsapp|skype|kik|dm\\s*me|pm\\s*me|add\\s*me\\s*on|voice\\s*chat|call\\s*me|phone\\s*number|my\\s*number)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_EDATE = Pattern.compile(
            "\\b(?:how\\s+old|your\\s+age|ur\\s+age|boy\\s+or\\s+girl|are\\s+you\\s+a\\s+(?:girl|boy)|r\\s+u\\s+a\\s+(?:girl|boy)|u\\s+a\\s+(?:girl|boy)|where\\s+(?:do\\s+you|r\\s+u|are\\s+you)\\s+(?:live|from)|wanna\\s+date|will\\s+you\\s+date|be\\s+my\\s+(?:gf|bf|girlfriend|boyfriend)|e-?date|edating|marry\\s+me|kiss\\s+me|love\\s+you|babygirl|send\\s+pic|face\\s+reveal|real\\s+name|home\\s+address|what\\s+school|my\\s+school)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUS_NSFW = Pattern.compile(
            "\\b(?:nsfw|erp|porn|hentai|nudes?|naked|horny|moan|cock|pussy|boobs|tits|strip|dox|ddos|swat|nigger|nigga|faggot|kys|kill\\s+yourself)\\b",
            Pattern.CASE_INSENSITIVE);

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
        boolean flagged = flagReason != null;

        long now = System.currentTimeMillis();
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
        if (SUS_NSFW.matcher(text).find()) return "NSFW/Harm";
        if (SUS_EDATE.matcher(text).find()) return "E-Date/PII";
        if (SUS_SOCIAL.matcher(text).find()) return "Social";
        if (SUS_LINK.matcher(text).find()) return "Link/URL";
        if (!IntelStore.extractAllIpsFromLine(text).isEmpty()) return "IP";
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
