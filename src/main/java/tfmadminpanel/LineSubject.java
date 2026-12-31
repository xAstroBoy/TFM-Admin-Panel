package tfmadminpanel;

import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who a chat line is about, by how the line is built and never by which name happens to be somewhere in it:
 * "Spammer: /msg Victim hi" is the spammer's line. No game classes, so it can be checked outside the game.
 */
final class LineSubject {
    private static final String TAGS = "^(?:\\[[^\\[\\]]{1,24}\\]\\s*)*";
    private static final Pattern TIME = Pattern.compile("^\\[?\\d{1,2}:\\d{2}(?::\\d{2})?(?: ?[AaPp][Mm])?\\]?\\s+");
    /** "[SrA] Name: /command" of command spy. */
    private static final Pattern COMMAND = Pattern.compile(TAGS + "([A-Za-z0-9_]{1,16}):\\s+/");
    /** "[ADMIN] Name [SA]: hi" */
    private static final Pattern STAFF_CHAT = Pattern.compile(TAGS + "([A-Za-z0-9_]{1,16}) \\[[^\\[\\]]{1,24}\\]:\\s");
    /** "[Discord] [SA] Name: hi" and "[Discord] [SA] Name ↪ Replying to Other: hi" */
    private static final Pattern DISCORD = Pattern.compile("^\\[Discord\\]\\s*(?:\\[[^\\[\\]]{1,24}\\]\\s*)*([^<>:]{1,40}?)(?::| ↪)");
    /** Chat: the first name in angle brackets, whatever ranks and tags are in front. */
    private static final Pattern CHAT = Pattern.compile("^[^<>]*<([^<>]{1,60})>(?=\\s|:|$)");
    /** "Admin - Banning Name" */
    private static final Pattern STAFF_ACTION = Pattern.compile("^[^<>:]{1,40}? - (?=\\p{L})");
    private static final Pattern LIST = Pattern.compile("^[\\p{L} ]{1,40}: [A-Za-z0-9_]{1,16}(?:, [A-Za-z0-9_]{1,16})+$");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    /** Lines that somebody wrote, as the name shown and the text. Nicknames can have angle brackets of their own. */
    private static final Pattern[] WRITTEN = {
            // "[SA] Name: /w Other hi" of command spy, only for commands that say something
            Pattern.compile(TAGS + "([A-Za-z0-9_]{1,16}): /(?:(?:w|m|msg|tell|whisper|pm|dm|warn|smite) \\S+|r|reply|o|adminchat|me|say|bc|bcast|broadcast|ebc) (.+)$", Pattern.CASE_INSENSITIVE),
            Pattern.compile(TAGS + "([A-Za-z0-9_]{1,16}) \\[[^\\[\\]]{1,24}\\]: (.+)$"),
            // "[Name -> you] hi"
            Pattern.compile("^\\[([^\\[\\]]{1,40}) -> [^\\[\\]]{1,40}\\]:? (.+)$"),
            Pattern.compile("^\\[(Broadcast)\\] (.+)$"),
            Pattern.compile("^[^<:]{0,80}<(.{1,80}?)>+:? (.+)$"),
            Pattern.compile("^\\[Discord\\]\\s*(?:\\[[^\\[\\]]{1,24}\\]\\s*)*([^<>:]{1,60}?)(?: ↪ [^:]{1,80})?: (.+)$")};

    /** @param name as the line shows it */
    record Written(String name, String text) {
    }

    private LineSubject() {
    }

    /** What somebody wrote in chat, in a message, or in a command that says something. Null for any other line. */
    static Written written(String line) {
        // Commands other than those above say nothing.
        String plain = withoutTime(line);
        for (Pattern pattern : WRITTEN) {
            Matcher m = pattern.matcher(plain);
            if (m.find()) return new Written(m.group(1).trim(), m.group(2).trim());
            if (pattern == WRITTEN[0] && COMMAND.matcher(plain).find()) return null;
        }
        return null;
    }

    /** The line without the time that chat mods put in front. */
    static String withoutTime(String line) {
        return TIME.matcher(line).replaceFirst("");
    }

    /** Who typed the command or wrote the staff chat line, by their real name. Null if it's another kind of line. */
    static String writer(String line) {
        for (Pattern pattern : new Pattern[]{COMMAND, STAFF_CHAT}) {
            Matcher m = pattern.matcher(line);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /** If somebody wrote this in chat, so that names in the text say nothing about who it's about. */
    static boolean isChat(String line) {
        return CHAT.matcher(line).find() || DISCORD.matcher(line).find();
    }

    /** The name a chat line shows, a nickname with its ~, or null. */
    static String shownName(String line) {
        Matcher m = CHAT.matcher(line);
        if (m.find()) return m.group(1).trim();
        m = DISCORD.matcher(line);
        return m.find() ? m.group(1).trim() : null;
    }

    /** The writer of a chat line if the shown name is a real one. A nickname can be somebody else's name, so it isn't trusted. */
    static String chatWriter(String line) {
        String shown = shownName(line);
        // "Name*" is a real name with a mark behind it. Only a ~ in front makes it a nickname.
        if (shown != null) shown = shown.replaceAll("\\*+$", "");
        return shown != null && USERNAME.matcher(shown).matches() ? shown : null;
    }

    /** "Super Admins: One, Two, Three" is about nobody in particular. */
    static boolean isList(String line) {
        return LIST.matcher(line).find();
    }

    /** Of the known names, the one that a server line has first. After "Admin - " that's who it was done to. */
    static String mentioned(String line, Collection<String> known) {
        Matcher action = STAFF_ACTION.matcher(line);
        int start = action.find() ? action.end() : 0;
        String best = null;
        int bestAt = Integer.MAX_VALUE;
        for (String name : known) {
            if (name == null || name.length() < 3) continue;
            int at = wordAt(line, name, start);
            if (at >= 0 && at < bestAt) {
                best = name;
                bestAt = at;
            }
        }
        return best;
    }

    static boolean isStaffAction(String line) {
        return STAFF_ACTION.matcher(line).find();
    }

    private static int wordAt(String text, String word, int from) {
        for (int at = text.indexOf(word, from); at >= 0; at = text.indexOf(word, at + 1)) {
            int end = at + word.length();
            if ((at == 0 || !isNameChar(text.charAt(at - 1))) && (end == text.length() || !isNameChar(text.charAt(end)))) return at;
        }
        return -1;
    }

    private static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
    }
}
