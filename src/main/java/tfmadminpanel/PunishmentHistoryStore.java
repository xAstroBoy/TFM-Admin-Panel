package tfmadminpanel;

import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
    private static final DateTimeFormatter BOOK_DATE_FMT = DateTimeFormatter.ofPattern("MM/dd/yyyy - HH:mm", Locale.US);
    private static final Pattern BOOK_POINTS_PAT = Pattern.compile("Punishment points:\\s*(\\d+)\\s*/\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BOOK_ID_PAT = Pattern.compile("^#(\\d+)\\s+");

    private static String target = "";
    private static String pointsText = "";
    private static int pointsValue = -1;
    private static int pointsThreshold = 50;
    private static int page = 1;
    private static int totalPages = 1;
    private static boolean empty = false;
    private static String error = "";
    private static long updatedMs = 0L;
    private static final List<Entry> entries = new ArrayList<>();

    private PunishmentHistoryStore() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null) return;
            handle(message);
        });
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(target, page, totalPages, empty, error, updatedMs, List.copyOf(entries));
    }

    public static synchronized String pointsText() {
        return pointsText;
    }

    public static synchronized boolean pointsExceeded() {
        return pointsValue >= pointsThreshold && pointsValue > 0;
    }

    public static synchronized void clear() {
        target = "";
        pointsText = "";
        pointsValue = -1;
        entries.clear();
        empty = false;
        error = "";
        updatedMs = 0L;
    }

    /**
     * Formats the current punishment history snapshot as a clean plain-text report.
     */
    public static String formatExportText() {
        Snapshot snap = snapshot();
        String pts = pointsText();
        if (snap.entries().isEmpty() && snap.target().isBlank()) return "";

        String rawTarget = snap.target().isBlank() ? "unknown" : snap.target();
        StringBuilder sb = new StringBuilder();
        sb.append("TotalFreedom Punishment History Export\n");
        sb.append("======================================\n");
        sb.append("Target: ").append(rawTarget).append('\n');
        if (!pts.isEmpty()) {
            sb.append("Punishment Points: ").append(pts).append('\n');
        }
        sb.append("Total Records: ").append(snap.entries().size()).append('\n');
        sb.append("Exported: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US))).append("\n\n");

        for (Entry e : snap.entries()) {
            boolean rev = e.source() != null && e.source().startsWith("REVOKED:");
            sb.append('#').append(e.number()).append(" [").append(e.type()).append(']');
            if (rev) sb.append(" [REVOKED]");
            sb.append('\n');
            sb.append("  Target : ").append(e.target()).append('\n');
            sb.append("  By     : ").append(e.actor()).append('\n');
            sb.append("  Date   : ").append(e.appliedRaw());
            if (e.appliedRelative() != null && !e.appliedRelative().isBlank() && !e.appliedRelative().equals(e.appliedRaw())) {
                sb.append(" (").append(e.appliedRelative()).append(')');
            }
            sb.append('\n');
            if (e.expiresRaw() != null && !e.expiresRaw().isBlank() && !"N/A".equals(e.expiresRaw())) {
                sb.append("  Length : ").append(e.expiresRaw()).append('\n');
            }
            if (rev) {
                sb.append("  Appeal : ").append(e.source().substring("REVOKED:".length()).trim()).append('\n');
            }
            sb.append("  Reason : ").append(e.reason().isBlank() ? "No reason provided." : e.reason()).append("\n\n");
        }
        return sb.toString();
    }

    /**
     * Exports the current punishment history snapshot to a readable .txt file under
     * config/tfmadminpanel/exports/ph_<target>_<timestamp>.txt.
     */
    public static Path exportToTxt() {
        String content = formatExportText();
        if (content.isEmpty()) return null;

        Snapshot snap = snapshot();
        String rawTarget = snap.target().isBlank() ? "unknown" : snap.target();
        String safeTarget = rawTarget.replaceAll("[^a-zA-Z0-9._-]", "_");
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US));
        Path dir = LoaderPlatform.configDir().resolve("tfmadminpanel").resolve("exports");
        Path file = dir.resolve("ph_" + safeTarget + "_" + stamp + ".txt");

        try {
            Files.createDirectories(dir);
            Files.writeString(file, content, StandardCharsets.UTF_8);
            return file;
        } catch (IOException ex) {
            TfmAdminPanel.LOGGER.warn("Failed to export PH txt", ex);
            return null;
        }
    }

    /**
     * Parses TotalFreedomMod 7.0.0-Volt's /ph Written Book pages.
     * Returns true if the book was recognized as a TFM Punishment History book and ingested.
     */
    public static synchronized boolean tryIngestBook(List<Component> pages) {
        if (pages == null || pages.size() < 2) return false;

        // Verify page 1+ has the TFM punishment history field structure
        String firstEntryText = IntelStore.stripNoise(pages.get(1).getString());
        if (!firstEntryText.contains("Issued By:") || !firstEntryText.contains("Date and length:")) {
            return false;
        }

        // Parse overview page (page 0) for target, punishment points, and entry IDs
        String overview = IntelStore.stripNoise(pages.get(0).getString());
        String parsedTarget = "";
        String parsedPoints = "";
        int parsedPtsVal = -1;
        int parsedPtsMax = 50;
        List<Integer> overviewIds = new ArrayList<>();

        for (String rawLine : overview.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (parsedTarget.isEmpty() && !line.startsWith("#") && !line.startsWith("Punishment points:")) {
                parsedTarget = line.replaceAll("\\s+", " ").trim();
                continue;
            }
            Matcher pm = BOOK_POINTS_PAT.matcher(line);
            if (pm.find()) {
                parsedPtsVal = parseInt(pm.group(1), -1);
                parsedPtsMax = parseInt(pm.group(2), 50);
                parsedPoints = pm.group(1) + "/" + pm.group(2);
                continue;
            }
            Matcher im = BOOK_ID_PAT.matcher(line);
            if (im.find()) {
                overviewIds.add(parseInt(im.group(1), 0));
            }
        }

        List<Entry> parsed = new ArrayList<>();
        for (int i = 1; i < pages.size(); i++) {
            String pageStr = IntelStore.stripNoise(pages.get(i).getString());
            int id = (i - 1 < overviewIds.size()) ? overviewIds.get(i - 1) : i;
            Entry e = parseBookEntryPage(id, pageStr, parsedTarget);
            if (e != null) {
                parsed.add(e);
                if (parsedTarget.isEmpty() && !e.target().isBlank() && !"(unknown)".equals(e.target())) {
                    parsedTarget = e.target();
                }
            }
        }

        if (parsed.isEmpty()) return false;

        target = parsedTarget.isEmpty() ? "(unknown)" : parsedTarget;
        pointsText = parsedPoints;
        pointsValue = parsedPtsVal;
        pointsThreshold = parsedPtsMax;
        page = 1;
        totalPages = 1;
        empty = false;
        error = "";
        entries.clear();
        entries.addAll(parsed);
        updatedMs = System.currentTimeMillis();
        PunishmentLog.merge(counted(parsed));
        return true;
    }

    /** The entries of a book for {@link PunishmentLog}, which keeps them. */
    private static List<PunishmentLog.Found> counted(List<Entry> parsed) {
        List<PunishmentLog.Found> out = new ArrayList<>();
        for (Entry e : parsed) {
            try {
                long time = LocalDateTime.parse(e.appliedRaw().trim(), BOOK_DATE_FMT).toInstant(ZoneOffset.UTC).toEpochMilli();
                PunishmentLog.Found found = PunishmentLog.history(e.target(), e.type(), time, e.reason(), e.source().startsWith("REVOKED:"));
                if (found != null) out.add(found);
            } catch (java.time.format.DateTimeParseException ignored) {
                // Without a date it can't be told apart from the others.
            }
        }
        return out;
    }

    private static Entry parseBookEntryPage(int id, String text, String fallbackTarget) {
        String name = fallbackTarget;
        String type = "UNKNOWN";
        String appeal = "";
        String actor = "Unknown";
        String dateRaw = "";
        String length = "";
        StringBuilder reason = new StringBuilder();

        String section = "";
        int dateLines = 0;
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.equals("[Back to Overview]")) break;
            if (line.equals("Name:")) { section = "name"; continue; }
            if (line.equals("Type:")) { section = "type"; continue; }
            if (line.equals("Appeal:")) { section = "appeal"; continue; }
            if (line.equals("Issued By:")) { section = "actor"; continue; }
            if (line.equals("Date and length:")) { section = "date"; dateLines = 0; continue; }
            if (line.equals("Reason:")) { section = "reason"; continue; }
            if (line.isEmpty()) continue;

            switch (section) {
                case "name" -> name = line;
                case "type" -> type = line;
                case "appeal" -> appeal = appeal.isEmpty() ? line : (appeal + " " + line);
                case "actor" -> actor = line;
                case "date" -> {
                    if (dateLines == 0) dateRaw = line;
                    else length = length.isEmpty() ? line : (length + " " + line);
                    dateLines++;
                }
                case "reason" -> {
                    if (!reason.isEmpty()) reason.append(' ');
                    reason.append(line);
                }
                default -> {}
            }
        }

        String shortDate = dateRaw.length() >= 10 ? dateRaw.substring(0, 10) : dateRaw;
        String relDate = toRelativeBookDate(dateRaw);
        String source = appeal.isEmpty() ? "" : ("REVOKED: " + appeal);

        return new Entry(
                id,
                shortDate,
                type,
                name,
                actor,
                dateRaw,
                relDate,
                length.isEmpty() ? "N/A" : length,
                length.isEmpty() ? "N/A" : length,
                reason.toString(),
                source,
                ""
        );
    }

    private static String toRelativeBookDate(String raw) {
        if (raw == null || raw.isBlank()) return "";
        try {
            Instant instant = LocalDateTime.parse(raw.trim(), BOOK_DATE_FMT).toInstant(ZoneOffset.UTC);
            long secs = Duration.between(Instant.now(), instant).getSeconds();
            boolean past = secs < 0;
            String dur = formatDuration(Math.abs(secs));
            return past ? (dur + " ago") : ("in " + dur);
        } catch (Exception e) {
            return raw;
        }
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

    static String formatDuration(long totalSeconds) {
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
