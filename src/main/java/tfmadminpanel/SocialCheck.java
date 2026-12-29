package tfmadminpanel;

import org.jspecify.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Finds players sharing or asking for a way to talk outside the game: Discord, Snapchat, phone numbers and so on.
 * Talking about an app, or sending someone to a Discord server, is fine. Free of Minecraft types, so logs can be replayed through it.
 */
public final class SocialCheck {
    /** @param shared true if they gave a contact away, false if they asked for one. */
    public record Found(boolean shared, String detail) {
        public String tag() {
            return shared ? "SOCIAL" : "SOCIAL?";
        }
    }

    private record Last(List<String> lines, long time) {
    }

    /** Signs of one player this close together may be one sentence. */
    private static final long RUN_MS = 20_000L;

    private static final String APP = "(?:d[i1!]s[ck]?h?[o0]r?d|discrod|sn[a4]p(?: ?ch?[a4]t)?s?|[i1!]nst[a4](?: ?gr[a4]m)?|t[i1!]c?k ?t[o0]c?k|wh?ats ?app|telegram|facebook|fb|twitter|skype|k[i1]k|wechat|bereal)";
    private static final String GAME = "(?:r[o0]bl[o0]x|rblx|steam|xbox|psn)";
    /** Too short to mean anything unless a name follows. */
    private static final String SHORT = "(?:dc|disc|ig|sc|tt|tele)";
    private static final String ANY = "(?:" + APP + "|" + GAME + "|" + SHORT + ")";
    private static final String ASKED_FOR = "(?:" + APP + "|" + SHORT + "|(?:phone )?number|phone|e ?mail|socials?(?: media)?)";
    /** Not the app of a person. */
    private static final String NOT_A_SERVER = "(?! ?(?:server|link|invite|bot|channel|group|one\\b|\\d))";
    /** Someone telling others never to share their Snapchat uses the same words. */
    private static final Pattern ADVICE = Pattern.compile("\\b(?:never|dont|do not|not to|stop|should not|shouldnt|wont|will not|cant|can not|cannot)(?: \\w+){0,2} (?:share|give|send|tell|post|ask|add|use)\\b");

    private static final String NOT_A_NAME = "(?!(?:the|this|that|not|no|and|but|for|with|you|your|are|was|were|has|had|have|its|too|also|very|really|just|now|here|there|what|why|how|who|when|where"
            + "|server|link|join|invite|bot|channel|broken|gone|down|banned|private|secret|better|best|worse|bad|good|hacked|deleted|blocked|lagging|open|closed|off|on|none|nothing|idk|yes|nope|free|dead|cool|fun|safe|unsafe|dangerous|full|working|acting|being|in|at|to|so|a|an|my|our|or)\\b)";
    private static final String NAME = "@?" + NOT_A_NAME + "[a-z0-9_.]{3,32}";
    /** Something nobody would write as a word. */
    private static final String ODD_NAME = "(?:@[a-z0-9_.]{3,32}|(?=[a-z0-9_.]*[a-z])(?=[a-z0-9_.]*(?:\\d|_))[a-z0-9_.]{4,32})";

    /** Contacts as such, whatever is written around them. */
    private static final Pattern CONTACT = Pattern.compile(
            "[a-z0-9_.]{2,32}#\\d{4}(?!\\d)"
                    + "|[a-z0-9._%+-]{2,}(?:@| ?\\(at\\) ?)[a-z0-9-]{2,}(?:\\.| ?\\(dot\\) ?)[a-z]{2,}"
                    + "|[a-z0-9._%+-]{3,} at (?:gmail|hotmail|outlook|yahoo|icloud|proton)\\b"
                    + "|(?<![\\d.+])(?:\\+?\\d{1,3}[ .-])?(?:\\(\\d{3}\\) ?|\\d{3}[.-])\\d{3}[ .-]\\d{4}(?![\\d.])"
                    + "|(?<!\\d)\\+\\d{1,3}(?:[ .-]?\\d){8,12}(?!\\d)"
                    + "|(?:snapchat\\.com/|instagram\\.com/|tiktok\\.com/@|t\\.me/|wa\\.me/|facebook\\.com/|discord(?:app)?\\.com/users/)[a-z0-9_.@/+-]+");

    private static final Pattern SHARED = Pattern.compile("(?<![a-z0-9])(?:"
            + "(?:my|mein|mi|mon|il mio|meu) (?:new |real |other |main )?" + ANY + "(?: ?(?:acc|account|name|user|username|id|tag))?(?: ?(?:is|es|ist|est|e|[:=>-])){1,3} ?" + NAME
            + "|(?<!music )" + ANY + "(?: (?:acc|account|name|user|username|id|tag))? ?(?:[:=]|-?>) ?" + NAME
            + "|(?:share|give|send|tell)(?: (?:you|u|ya))? my (?:" + APP + "|" + SHORT + "|(?:phone )?number|e ?mail|socials?)(?![a-z0-9])" + NOT_A_SERVER
            + "|(?:" + APP + "|" + GAME + ") - " + NAME
            + "|(?:" + APP + "|" + GAME + ") " + ODD_NAME
            + "|" + ODD_NAME + " (?:on|in) (?:my )?" + ANY + "(?![a-z0-9])"
            + "|(?:add|follow|friend|text|message|msg|dm|pm|call|find) me (?:up )?(?:on|in|at|with) " + ANY + "(?![a-z0-9])" + NOT_A_SERVER
            + "|(?:hmu|hit me up) (?:on|in) " + ANY + "(?![a-z0-9])" + NOT_A_SERVER
            + "|(?:add|text|call) my (?:" + APP + "|" + SHORT + "|number|phone)(?![a-z0-9])" + NOT_A_SERVER
            + ")");

    private static final String YOUR = "(?:your|ur|yur|yo|you|u)";
    private static final Pattern ASKED = Pattern.compile("(?<![a-z0-9])(?:"
            + "(?:do|did) (?:you|u|ya|yu) (?:have|hav|hv|use|got)(?: a| an| any| " + YOUR + ")?(?: other)? (?:" + APP + "|" + SHORT + "|phone number|socials?(?: media)?)"
            + "|(?:what|wat|wut|wht)(?:s| is| are)? " + YOUR + " (?:real |other )?" + ASKED_FOR
            + "|(?:can|may|could) i (?:have|hav|get|see) " + YOUR + " (?:real |other )?" + ASKED_FOR
            + "|(?:give|gimme|send|tell|drop|share)(?: me)? " + YOUR + " (?:real |other )?" + ASKED_FOR
            + "|(?:i want|i need|want|need) (?:your|ur) (?:real |other )?" + ASKED_FOR
            + "|(?:lets|let us|can we|we can|wanna|want to|we should) (?:talk|chat|go|move|text|call|vc|speak)(?: [a-z]+){0,2} (?:on|to|in) " + APP
            + "|(?:tienes|tenes|dame tu|pasame tu|cual es tu|hai|dammi il tuo|qual e il tuo|tens|tem|voce tem|me passa (?:o )?(?:seu|teu)|qual (?:e )?(?:o )?(?:seu|teu)|tu as|t as|as tu|donne ton|hast du|gib mir dein|wie ist dein)(?: un| una| ein)? (?:" + APP + "|" + SHORT + "|numero|nummer)"
            + ")(?![a-z0-9])" + NOT_A_SERVER
            + "|^(?:" + YOUR + " )?(?:" + APP + "|dc|ig|socials) ?\\?+$");

    private final Map<String, Last> last = new HashMap<>();

    /** Takes a player's next sign or book. It may finish what they began on the sign before. */
    public synchronized @Nullable Found accept(String player, List<String> lines, long now) {
        last.values().removeIf(l -> now - l.time() > RUN_MS);
        Last before = last.put(player.toLowerCase(Locale.ROOT), new Last(lines, now));
        Found found = check(lines);
        if (found != null || before == null || check(before.lines()) != null) return found;
        List<String> both = new ArrayList<>(before.lines());
        both.addAll(lines);
        return check(both);
    }

    static @Nullable Found check(List<String> lines) {
        String text = String.join(" ", lines);
        // Signs cut words at the end of a line ("my disc" + "ord is"), so try that reading as well.
        List<String> readings = lines.size() > 1 ? List.of(text, String.join("", lines)) : List.of(text);
        boolean advice = false;
        for (String reading : readings) {
            String clean = clean(reading);
            if (CONTACT.matcher(clean).find()) return new Found(true, "shared a contact: \"" + text + "\"");
            advice |= ADVICE.matcher(clean).find() || GroomDetector.WARNING.matcher(GroomDetector.normalize(reading)).find();
        }
        if (advice) return null;
        for (String reading : readings) {
            String clean = clean(reading);
            if (SHARED.matcher(clean).find()) return new Found(true, "shared a contact: \"" + text + "\"");
            if (ASKED.matcher(clean).find()) return new Found(false, "asked for a contact: \"" + text + "\"");
        }
        return null;
    }

    /** The text without contacts, so it can be given to someone else. */
    static String withoutContacts(String text) {
        // Case is ignored here, so the text keeps its own.
        return Pattern.compile(CONTACT.pattern(), Pattern.CASE_INSENSITIVE).matcher(text).replaceAll("***");
    }

    /** Lowercase without fancy letters, color codes or spacing tricks. Unlike the grooming check, it keeps punctuation and digits. */
    private static String clean(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        s = s.replaceAll("[&§][0-9a-fk-or](?=\\S)", "").replaceAll("['’`\"]", "").replaceAll("[\\s,!]+", " ").trim();
        // Four or more single letters in a row are one spaced-out word.
        return Pattern.compile("(?<![a-z0-9])[a-z0-9](?:[ ._*-][a-z0-9]){3,}(?![a-z0-9])").matcher(s).replaceAll(r -> r.group().replaceAll("[ ._*-]", ""));
    }
}
