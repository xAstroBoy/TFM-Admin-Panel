package tfmadminpanel;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds text that is small to send but endless to read: a translation that repeats its argument,
 * inside another that does the same, and so on. Each translation is measured as it is created,
 * from the sizes of its arguments, so nothing is ever written out.
 */
public final class TextBombs {
    /** Parts a text may have once written out; long chat messages have a few hundred. */
    static final long LIMIT = 20_000L;
    /** The size of a text that was a bomb, so that everything around it is one too. */
    static final long BOMB = 1L << 40;
    /** Arguments this small can't add up to much, and most texts stop here. */
    private static final int SMALL = 8;
    private static final Object REPLACEMENT = "[blocked]";
    // As in the game's TranslatableContents.
    private static final Pattern FORMAT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");

    /** On the game's translations. */
    public interface Sized {
        /** The parts it has written out, or 0 when not measured yet. */
        long tfm$size();
    }

    private TextBombs() {
    }

    /** Measures a new translation, and empties its arguments when it is a bomb. */
    public static long measure(String key, String fallback, Object[] args) {
        if (args == null || args.length == 0) return 1;
        long[] sizes = new long[args.length];
        long sum = 1, largest = 0;
        for (int i = 0; i < args.length; i++) {
            sizes[i] = args[i] instanceof Component c ? size(c) : 1;
            sum = Math.min(BOMB, sum + sizes[i]);
            largest = Math.max(largest, sizes[i]);
        }
        if (largest <= SMALL) return sum;
        Language language = Language.getInstance();
        long total = largest >= BOMB ? BOMB
                : written(fallback != null ? language.getOrDefault(key, fallback) : language.getOrDefault(key), sizes);
        if (total <= LIMIT) return Math.max(sum, total);
        if (!CrashGuard.enabled()) return Math.min(total, BOMB - 1);
        CrashGuard.notice("text that repeats itself endlessly");
        for (int i = 0; i < args.length; i++) {
            if (sizes[i] > SMALL) args[i] = REPLACEMENT;
        }
        return BOMB;
    }

    /** The parts of a translation written out, from the sizes of its arguments. */
    static long written(String format, long[] sizes) {
        long total = 1;
        int next = 0;
        Matcher matcher = FORMAT.matcher(format);
        while (matcher.find()) {
            if (!"s".equals(matcher.group(2))) continue;
            int index;
            try {
                index = matcher.group(1) != null ? Integer.parseInt(matcher.group(1)) - 1 : next++;
            } catch (NumberFormatException e) {
                continue;
            }
            if (index >= 0 && index < sizes.length) total = Math.min(BOMB, total + sizes[index]);
        }
        return total;
    }

    private static long size(Component text) {
        long size = text.getContents() instanceof Sized sized ? Math.max(1, sized.tfm$size()) : 1;
        for (Component sibling : text.getSiblings()) size = Math.min(BOMB, size + size(sibling));
        return size;
    }
}
