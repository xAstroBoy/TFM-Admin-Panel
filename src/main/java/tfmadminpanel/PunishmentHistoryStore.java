package tfmadminpanel;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Captures and parses TotalFreedomMod's /punishmenthistory (/ph) output,
 * including the rich HoverEvent.ShowText details (Reason, Applied, Expires, Source, UUID).
 */
public final class PunishmentHistoryStore {
    public record Entry(
            int number,
            String dateShort,
            String type,
            String target,
            String actor,
            String appliedRaw,
            String appliedRelative,
            String expiresRaw,
            String expiresRelative,
            String reason,
            String source,
            String uuid
    ) {
    }

    public record Snapshot(
            String target,
            int page,
            int totalPages,
            boolean empty,
            String error,
            long updatedMs,
            List<Entry> entries
    ) {
    }

    // "History for Steve (1/3, UTC)"
    private static final Pattern HEADER_PAT = Pattern.compile("^History for (.+?) \\((\\d+)/(\\d+), UTC\\)$");
    // "No punishment history found for Steve."
    private static final Pattern EMPTY_PAT = Pattern.compile("^No punishment history found for (.+?)\\.$");
    // "1. 12/19/26 TEMPBAN by AdminName"
    private static final Pattern ENTRY_PAT = Pattern.compile("^(\\d+)\\.\\s+(\\d{2}/\\d{2}/\\d{2})\\s+(\\S+)\\s+by\\s+(.+)$");
    private static final DateTimeFormatter HISTORY_FMT = DateTimeFormatter.ofPattern("MM/dd/yy HH:mm", Locale.US);

    private static String target = "";
    private static int page = 1;
    private static int totalPages = 1;
    private static boolean empty = false;
    private static String error = "";
    private static long updatedMs = 0L;
    private static final List<Entry> entries = new ArrayList<>();

    private PunishmentHistoryStore() {
    }

    public static void register() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || message == null) return;
            handle(message);
        });
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(target, page, totalPages, empty, error, updatedMs, List.copyOf(entries));
    }

    private static synchronized void handle(Component message) {
        String plain = message.getString().trim();
        if (plain.isEmpty()) return;

        Matcher hm = HEADER_PAT.matcher(plain);
        if (hm.matches()) {
            target = hm.group(1).trim();
            page = parseInt(hm.group(2), 1);
            totalPages = parseInt(hm.group(3), 1);
            empty = false;
            error = "";
            entries.clear();
            updatedMs = System.currentTimeMillis();
            return;
        }

        Matcher em = EMPTY_PAT.matcher(plain);
        if (em.matches()) {
            target = em.group(1).trim();
            page = 1;
            totalPages = 1;
            empty = true;
            error = "";
            entries.clear();
            updatedMs = System.currentTimeMillis();
            return;
        }

        if (plain.startsWith("Punishment history is unavailable") || plain.startsWith("Punishment history lookup failed")) {
            error = plain;
            updatedMs = System.currentTimeMillis();
            return;
        }

        Matcher rm = ENTRY_PAT.matcher(plain);
        if (rm.matches()) {
            int num = parseInt(rm.group(1), entries.size() + 1);
            String dateShort = rm.group(2);
            String type = rm.group(3);
            String actor = rm.group(4).trim();

            String hover = extractHoverText(message);
            String hTarget = target;
            String hActor = actor;
            String hType = type;
            String applied = dateShort;
            String expires = "Never";
            String reason = "";
            String source = "";
            String uuid = "";

            if (hover != null && !hover.isEmpty()) {
                for (String line : hover.split("\\r?\\n")) {
                    String t = line.trim();
                    if (t.startsWith("Type: ")) hType = t.substring(6).trim();
                    else if (t.startsWith("Target: ")) hTarget = t.substring(8).trim();
                    else if (t.startsWith("Issued by: ")) hActor = t.substring(11).trim();
                    else if (t.startsWith("Applied: ")) applied = t.substring(9).trim();
                    else if (t.startsWith("Expires: ")) expires = t.substring(9).trim();
                    else if (t.startsWith("Reason: ")) reason = t.substring(8).trim();
                    else if (t.startsWith("Source: ")) source = t.substring(8).trim();
                    else if (t.startsWith("UUID: ")) uuid = t.substring(6).trim();
                }
            }

            entries.add(new Entry(
                    num,
                    dateShort,
                    hType,
                    hTarget,
                    hActor,
                    applied,
                    toRelative(applied),
                    expires,
                    expires.equalsIgnoreCase("Never") ? "Never" : toRelative(expires),
                    reason,
                    source,
                    uuid
            ));
            updatedMs = System.currentTimeMillis();
        }
    }

    private static String extractHoverText(Component comp) {
        if (comp == null) return null;
        HoverEvent he = comp.getStyle().getHoverEvent();
        if (he instanceof HoverEvent.ShowText st) {
            return st.value().getString();
        }
        for (Component sib : comp.getSiblings()) {
            String found = extractHoverText(sib);
            if (found != null) return found;
        }
        return null;
    }

    private static String toRelative(String raw) {
        if (raw == null || raw.isBlank()) return "";
        try {
            Instant instant = LocalDateTime.parse(raw.trim(), HISTORY_FMT).toInstant(ZoneOffset.UTC);
            long secs = Duration.between(Instant.now(), instant).getSeconds();
            boolean past = secs < 0;
            long abs = Math.abs(secs);
            String dur = formatDuration(abs);
            return past ? (dur + " ago") : ("in " + dur);
        } catch (Exception e) {
            return raw;
        }
    }

    private static String formatDuration(long totalSeconds) {
        if (totalSeconds < 60) return Math.max(1, totalSeconds) + "s";
        long days = totalSeconds / 86400;
        long rem = totalSeconds % 86400;
        long hours = rem / 3600;
        rem %= 3600;
        long minutes = rem / 60;
        StringBuilder sb = new StringBuilder();
        int parts = 0;
        if (days > 0) { sb.append(days).append('d'); parts++; }
        if (hours > 0 && parts < 2) { if (!sb.isEmpty()) sb.append(' '); sb.append(hours).append('h'); parts++; }
        if (minutes > 0 && parts < 2) { if (!sb.isEmpty()) sb.append(' '); sb.append(minutes).append('m'); }
        return sb.toString();
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    public static int typeColor(String type) {
        if (type == null) return 0xFFF4F5EF;
        String u = type.toUpperCase(Locale.ROOT);
        if (u.contains("PERM") || u.equals("BAN") || u.contains("IP")) return 0xFFFF5F66;
        if (u.contains("TEMP") || u.contains("LOCK")) return 0xFFFFB347;
        if (u.contains("MUTE") || u.contains("STFU") || u.contains("WARN") || u.contains("KICK") || u.contains("STRIKE")) return 0xFFFFE066;
        return 0xFF7CC8FF;
    }
}
