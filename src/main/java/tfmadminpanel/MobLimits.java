package tfmadminpanel;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The server's mob limiter settings, read from what /moblimiter prints after every change.
 * Null until it was printed once.
 */
final class MobLimits {
    private static final String ENTRY = "([a-z0-9_.-]+):([a-z0-9_./-]+)(?:: (\\d+))?";
    private static final Pattern ONE = Pattern.compile(ENTRY);
    private static final Pattern LIST = Pattern.compile(ENTRY + "(?:(?:, and |, | and )" + ENTRY + ")*");

    /** Types that can't spawn at all. */
    static @Nullable Map<String, Integer> blocked;
    /** Limits for all worlds together, and for each chunk. */
    static @Nullable Map<String, Integer> global, chunk;

    /** The list that the next line fills. */
    private static @Nullable Map<String, Integer> next;

    private MobLimits() {
    }

    static void read(String message) {
        String line = message.strip();
        if (line.startsWith("MobLimiter enabled") || line.startsWith("MobLimiter disabled")) {
            // Lists without entries aren't printed. The blocked types also aren't while it's off.
            if (line.startsWith("MobLimiter enabled")) blocked = new LinkedHashMap<>();
            global = new LinkedHashMap<>();
            chunk = new LinkedHashMap<>();
            next = null;
        } else if (line.equals("Currently blocked entity types:")) {
            next = blocked = new LinkedHashMap<>();
        } else if (line.equals("Per-type world-wide limits:")) {
            next = global = new LinkedHashMap<>();
        } else if (line.equals("Per-type per-chunk limits:")) {
            next = chunk = new LinkedHashMap<>();
        } else if (next != null && LIST.matcher(line).matches()) {
            Matcher entry = ONE.matcher(line);
            while (entry.find()) next.put(entry.group(2), entry.group(3) == null ? 0 : Integer.parseInt(entry.group(3)));
            next = null;
        }
    }
}
