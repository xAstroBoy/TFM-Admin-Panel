package tfmadminpanel;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites TotalFreedomMod's full ban/history date stamps into readable durations
 * ("until 2026-12-20 at 23:49:21 UTC" -> "for 1d 2h"), keeping the exact timestamp on hover.
 */
public final class BanTimeFormatter {
    // 1. Ban.DATE_FORMAT: "yyyy-MM-dd 'at' HH:mm:ss z" (optional leading "until ")
    private static final Pattern BAN_AT_PATTERN = Pattern.compile(
            "(until\\s+)?(\\d{4}-\\d{2}-\\d{2} at \\d{2}:\\d{2}:\\d{2} [A-Za-z0-9+\\-:/]{2,8})");
    // 2. FUtil.DATE_STORAGE_FORMAT: "EEE, d MMM yyyy HH:mm:ss Z" (optional leading "until ")
    private static final Pattern RFC_PATTERN = Pattern.compile(
            "(until\\s+)?([A-Z][a-z]{2}, \\d{1,2} [A-Z][a-z]{2} \\d{4} \\d{2}:\\d{2}:\\d{2} [+-]\\d{4})");
    // 3. Command_punishmenthistory: "MM/dd/yy HH:mm" (UTC)
    private static final Pattern HISTORY_PATTERN = Pattern.compile(
            "\\b(\\d{2}/\\d{2}/\\d{2} \\d{2}:\\d{2})\\b");

    private static final DateTimeFormatter HISTORY_FMT = DateTimeFormatter.ofPattern("MM/dd/yy HH:mm", Locale.US);

    private BanTimeFormatter() {
    }

    public static void register() {
        ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> {
            if (overlay || message == null) return message;
            return rewrite(message);
        });
    }

    /** Rewrites any TFM date stamp anywhere inside a Component tree while keeping colors & siblings. */
    public static Component rewrite(Component component) {
        MutableComponent out;
        if (component.getContents() instanceof PlainTextContents plain) {
            out = rewriteString(plain.text(), component.getStyle());
        } else {
            out = component.plainCopy().withStyle(component.getStyle());
        }
        for (Component sibling : component.getSiblings()) {
            out.append(rewrite(sibling));
        }
        return out;
    }

    private static MutableComponent rewriteString(String text, Style baseStyle) {
        if (text == null || text.isEmpty()) return Component.literal("").withStyle(baseStyle);
        // Fast path: skip strings with no digits
        if (!hasDigit(text)) return Component.literal(text).withStyle(baseStyle);

        MutableComponent result = tryPattern(text, baseStyle, BAN_AT_PATTERN, BanTimeFormatter::parseBanAt);
        if (result != null) return result;
        result = tryPattern(text, baseStyle, RFC_PATTERN, BanTimeFormatter::parseRfc);
        if (result != null) return result;
        result = tryPattern(text, baseStyle, HISTORY_PATTERN, BanTimeFormatter::parseHistory);
        if (result != null) return result;
        return Component.literal(text).withStyle(baseStyle);
    }

    @FunctionalInterface
    private interface TimeParser {
        Instant parse(String raw);
    }

    private static MutableComponent tryPattern(String text, Style baseStyle, Pattern pattern, TimeParser parser) {
        Matcher m = pattern.matcher(text);
        if (!m.find()) return null;
        MutableComponent root = Component.empty();
        int last = 0;
        do {
            if (m.start() > last) {
                root.append(Component.literal(text.substring(last, m.start())).withStyle(baseStyle));
            }
            boolean hasUntil = m.groupCount() >= 2 && m.group(1) != null;
            String rawDate = m.groupCount() >= 2 ? m.group(2) : m.group(1);
            Instant instant = parser.parse(rawDate);
            if (instant == null) {
                root.append(Component.literal(m.group(0)).withStyle(baseStyle));
            } else {
                String readable = formatRelative(instant, hasUntil);
                Style hoverStyle = baseStyle.withHoverEvent(new HoverEvent.ShowText(
                        Component.literal(rawDate).withStyle(ChatFormatting.GRAY)));
                root.append(Component.literal(readable).withStyle(hoverStyle));
            }
            last = m.end();
        } while (m.find());
        if (last < text.length()) {
            root.append(Component.literal(text.substring(last)).withStyle(baseStyle));
        }
        return root;
    }

    private static Instant parseBanAt(String raw) {
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd 'at' HH:mm:ss z", Locale.ENGLISH);
            Date d = fmt.parse(raw);
            return d != null ? d.toInstant() : null;
        } catch (ParseException e) {
            return null;
        }
    }

    private static Instant parseRfc(String raw) {
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH);
            Date d = fmt.parse(raw);
            return d != null ? d.toInstant() : null;
        } catch (ParseException e) {
            return null;
        }
    }

    private static Instant parseHistory(String raw) {
        try {
            return LocalDateTime.parse(raw, HISTORY_FMT).toInstant(ZoneOffset.UTC);
        } catch (Exception e) {
            return null;
        }
    }

    /** Formats an instant relative to now: "for 1d 2h", "in 45m", or "3h 12m ago". */
    private static String formatRelative(Instant target, boolean hadUntilPrefix) {
        long diffSec = Duration.between(Instant.now(), target).getSeconds();
        boolean future = diffSec >= 0;
        // Round up slightly for fresh tempbans (e.g. 59m 59s -> 1h)
        long abs = Math.abs(diffSec);
        if (future && abs >= 55) abs += 5;
        String dur = formatDuration(abs);
        if (future) {
            return hadUntilPrefix ? "for " + dur : "in " + dur;
        }
        return dur + " ago";
    }

    private static String formatDuration(long totalSeconds) {
        if (totalSeconds < 60) return Math.max(1, totalSeconds) + "s";
        long days = totalSeconds / 86400;
        long hours = (totalSeconds % 86400) / 3600;
        long mins = (totalSeconds % 3600) / 60;
        long secs = totalSeconds % 60;
        StringBuilder sb = new StringBuilder();
        if (days > 0) {
            sb.append(days).append('d');
            if (hours > 0) sb.append(' ').append(hours).append('h');
            else if (mins > 0 && days < 7) sb.append(' ').append(mins).append('m');
        } else if (hours > 0) {
            sb.append(hours).append('h');
            if (mins > 0) sb.append(' ').append(mins).append('m');
        } else {
            sb.append(mins).append('m');
            if (secs > 0 && mins < 10) sb.append(' ').append(secs).append('s');
        }
        return sb.toString();
    }

    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') return true;
        }
        return false;
    }
}
