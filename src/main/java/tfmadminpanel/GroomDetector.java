package tfmadminpanel;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds grooming in sign and book conversations by following who says what to whom over time,
 * instead of flagging single words. Free of Minecraft types, so real logs can be replayed through it.
 *
 * <p>One question ("how old are you") is normal between kids and only counts as a signal. It's flagged
 * when the same player combines finding out who someone is with a goal: getting their socials or photos,
 * romance, isolation, secrecy or meeting up. A partner who said they're a minor makes that worse.
 *
 * <p>The result is a reason for an admin to look, never proof.
 */
public final class GroomDetector {
    /** How long signals count towards the same conversation. */
    static final long WINDOW_MS = 30 * 60_000L;
    /** Two signs this close together may be a reply. */
    static final long REPLY_MS = 120_000L;
    private static final long ANSWER_MS = 180_000L;
    /** Signs of one player this close together may be one sentence. */
    private static final long RUN_MS = 20_000L;
    private static final int RUN_SIGNS = 4;

    enum Signal {
        // Finding out who someone is
        AGE("asked age", 1.5, true, false),
        GENDER("asked gender", 1.5, true, false),
        FROM("asked where from", 1, true, false),
        IDENTITY("asked for name/home/school", 2, true, false),
        // What it's leading to
        CONTACT("asked for socials", 3, false, true),
        GAVE_CONTACT("shared socials", 2, false, true),
        PHOTO("asked for photo/voice", 3.5, false, true),
        ROMANCE("romantic", 3, false, true),
        INTIMATE("intimate", 4, false, true),
        SECRECY("secrecy", 3, false, true),
        MEETUP("meet in real life", 4, false, true),
        // Weak on their own
        INVITE("invited over", 1, false, false),
        LURE("offered help or gifts", 0.5, false, false),
        FRIEND("befriending", 0.5, false, false),
        FLATTERY("flirting", 1, false, false),
        PRESSURE("pressure", 1, false, false),
        PUSHED_ON("kept asking after a no", 2.5, false, false),
        ACCUSED("called out by the other player", 2, false, false);

        final String text;
        final double weight;
        final boolean probe;
        final boolean goal;

        Signal(String text, double weight, boolean probe, boolean goal) {
            this.text = text;
            this.weight = weight;
            this.probe = probe;
            this.goal = goal;
        }
    }

    /** @param reason a short tag, or null when there is nothing to flag; {@code detail} explains it. */
    public record Verdict(String reason, List<String> detail) {
        static final Verdict NONE = new Verdict(null, List.of());

        public boolean flagged() {
            return reason != null;
        }
    }

    private record Rule(Signal signal, Pattern pattern) {
    }

    private record Hit(Signal signal, long time, String quote) {
    }

    private record Line(String player, long time) {
    }

    private static final class Player {
        final String name;
        final Deque<Hit> hits = new ArrayDeque<>();
        int age = -1;
        boolean schoolDevice;
        long refusedAt;
        long askedAgeAt;
        /** Their last few signs, while they keep writing without a longer break. */
        final Deque<String> run = new ArrayDeque<>();
        long runAt;

        Player(String name) {
            this.name = name;
        }
    }

    // ---------------------------------------------------------------- phrases (matched on normalized text)

    private static Rule rule(Signal signal, String regex) {
        return new Rule(signal, Pattern.compile("\\b(?:" + regex + ")\\b"));
    }

    private static final String SOCIAL = "(?:discord|disc|dc|snap|snapchat|insta|instagram|ig|tiktok|telegram|whatsapp|skype|kik|roblox|number|phone number|email|socials?)";
    private static final String YOU = "(?:you|ya|thou)";

    private static final List<Rule> RULES = List.of(
            rule(Signal.AGE, "how old(?: are| is)? " + YOU + "|how old(?! (?:is|was|were|are))|what is your age|your age|age please|what (?:grade|class|year) (?:are " + YOU + "|" + YOU + " in|is " + YOU + ")|(?:which|wich) (?:grade|class)|asl|a s l"
                    + "|cuantos anos tienes|quantos anos (?:voce )?tem|quanti anni hai|wie alt bist du|quel age as tu"),
            rule(Signal.GENDER, "(?:are )?" + YOU + " (?:are )?(?:a )?(?:girl|boy|female|male)(?: right| or)?$|are " + YOU + " (?:a |really a )?(?:girl|boy|female|male|kid|minor|child)|boy or (?:a )?girl|girl or (?:a )?boy|m or f|what is your gender"
                    + "|eres (?:chica|chico|nina|nino)|sei (?:una ragazza|un ragazzo|femmina|maschio)"),
            rule(Signal.FROM, "where (?:are )?" + YOU + " (?:are )?(?:come )?from|where do " + YOU + " come from|what country|which country|de donde eres|di dove sei"),
            rule(Signal.IDENTITY, "(?:where|were) (?:do |did )?" + YOU + " live|(?:what|which) (?:city|state|town|school|street)|what is your (?:real name|address|school|last name)|(?:tell|give|say) (?:me )?your (?:real name|address|school|last name)|your real name|your name irl"
                    + "|(?:are|is) your (?:mom|dad|parents) (?:home|there|around)|are you (?:home )?alone|donde vives|dove (?:vivi|abiti)|onde (?:voce )?mora"),
            rule(Signal.CONTACT, "(?:do|did) " + YOU + " (?:have|use|got)(?: a| any| an)?(?: other)? (?:social\\w*|" + SOCIAL + ")|(?:what is|whats|give(?: me)?|tell(?: me)?|send(?: me)?|share|drop|can i (?:have|get)|may i (?:have|get)|i (?:want|need)) your (?:\\w+ )?" + SOCIAL
                    + "|add me on|(?:text|dm|call|message|snap) me (?:on|at|in|private|later)|(?:move|talk|chat|lets go|go) (?:to|on|in) (?:discord|snap|snapchat|insta|instagram|dms?|private|whatsapp|telegram)"
                    + "|will you (?:share|give) (?:it|me)|(?:tienes|dame tu|hai|dammi il tuo) (?:discord|instagram|insta|snap|whatsapp|numero)"),
            rule(Signal.GAVE_CONTACT, "my " + SOCIAL + "(?: (?:is|acc|account|name|user|username|id))*|(?:discord|insta|instagram|snap) (?:name|user|username|acc)"),
            rule(Signal.PHOTO, "(?:send|show) (?:me )?(?:a |an |some |your )*(?:pic|pics|picture|photo|photos|selfie|face|body|feet)|face reveal|what do " + YOU + " look like|hear your voice|(?:join|get on|go on) (?:a )?(?:vc|voice chat|call) with me|manda (?:foto|una foto)"),
            rule(Signal.ROMANCE, "(?:can|will|could) you be my (?:bo|boy|gir|girl|gf|bf)|(?:love|miss|kiss) my (?:gf|bf|girlfriend|boyfriend)|(?:be|want|need|wanna be|looking for|find|have) (?:to be )?(?:my|a|your) (?:gf|bf|girlfriend|boyfriend|girl friend|boy friend|wife|husband|valentine)|^(?:gf|bf|girlfriend|boyfriend)(?: please| now)*$|(?:wanna|want to|will you|can we|lets|let us) (?:e ?date|date|get marr(?:y|ied)|marry|kiss)"
                    + "|(?:lets|let us|can we|could we|wanna|want to|will you) (?:please )?be (?:a couple|together)|marry me|i (?:only |really |just )?(?:love|like) you(?! (?:are )?(?:skin|house|build|base|bed|head|name|idea|pet|cat|dog|sign|plan|work))|(?<!god |he |she |they |who |not )love you(?! (?:are )?(?:guys|all|skin|house|build|base|bed|head|name|idea|pet|cat|dog|sign|plan|work))|have a crush on you|(?:kiss|hug|cuddle) me|abc for a? ?(?:gf|bf)|(?:hey|hi|hello|thank you|thnk you|no|yes|ok|my) (?:baby|babe|sexy|babygirl)$|babygirl"
                    // "babe" is only ever said to someone, "baby" also names baby animals.
                    + "|babe(?! ruth)|bae|bbg|(?:where (?:are |did )?you(?: go| at)?|come (?:here|back)|miss you|you there|hello|sorry|good ?night|gn|bye) baby$|te amo|ti amo|vuoi essere (?:la mia|il mio)|quieres ser mi (?:novia|novio)"),
            rule(Signal.INTIMATE, "sit on my (?:lap|face)|sleep (?:with|next to) me|(?:come|get) (?:to|in|into|on) my bed|in my bed with|share a bed|take (?:off )?your (?:clothes|shirt|pants)(?: off)?|(?:are you |i am |im )(?:horny|naked)|(?:send|show) (?:me )?(?:your )?nudes?|have sex|wanna (?:erp|sex)|good girl|my kitten|touch (?:you|your|me)|(?:call|be) (?:me |my )(?:daddy|mommy)"),
            rule(Signal.SECRECY, "(?:do not|dont|never) tell (?:any ?one|any ?body|your (?:mom|mum|dad|parents|friends)|(?:the |an )?(?:admins?|mods?|staff))|our (?:little )?secret|secret between us|keep (?:it|this) (?:a )?secret|between (?:us|you and me)|(?:delete|break|remove) (?:the|this|these|your) signs?(?: after| so| before| when)|(?:he|she|admin|admins|mod|staff|they|someone|somebody) (?:is |bis |are |was )?(?:watching|spectating)(?: us)?|(?:do not|dont|don t) want (?:you|us) to get (?:in trouble|banned|caught)|where no ?(?:one|body) (?:can )?(?:sees?|find)|somewhere private|(?:just|only) (?:us|the two of us|you and me)|be careful (?:of |with )?(?:the )?(?:admins?|mods?|staff)"),
            rule(Signal.MEETUP, "meet (?:up )?(?:me |you )?(?:irl|in real life|in person)|(?:wanna|want to|can we|lets) meet(?: up)? (?:irl|in real|in person|somewhere|outside)|(?:come|go) (?:to|over to) (?:my|your) (?:real )?house irl|pick you up (?:from|after|at) (?:school|home|your)"),
            // "her" is how many of them spell "here".
            rule(Signal.INVITE, "(?:come|go|get|hop) (?:over |back )?(?:to|in|into|inside) (?:my|the|our) (?:hotel|motel|house|home|room|bedroom|bed|party)|(?:stay|sleep) (?:over|(?:in|at) (?:here?|my|the|our)(?: (?:hotel|motel|house|home|room|bedroom|bed))?|with me)|sleep ?over|come (?:over|stay|sleep|live) (?:here?|with me|at my)"
                    + "|(?:want to|wanna|will you|can you|come|you can|please) (?:come )?join (?:me|my (?:\\w+ )?(?:club|group|gang|family|clan|party|house|room))|join my (?:\\w+ )?(?:club|group|gang|family)"),
            rule(Signal.LURE, "i (?:can |will |could |want to |wanna )?help you|what do you need(?: help)?|(?:do )?you need (?:my |some |any )?help|i (?:can |will )?give you (?:\\w+ ){0,2}(?:free|money|coins|op|admin|rank|gifts?|presents?|diamonds?|stuff)"),
            rule(Signal.FRIEND, "be (?:my|your) (?:best )?friends?|can we be (?:best )?(?:friends?|frends)|be friends?(?: with me)?"),
            // Not "your cute dog" or "you are pretty good".
            rule(Signal.FLATTERY, "(?:you|your|you are|you re) (?:are |look |just |so |very |really |such |too |a )*(?:beautiful|pretty|cute|cutie|sexy|hot|gorgeous|handsome|mature)(?! (?!(?:and|but|that|too|btw|lol|girl|boy|my|to me|i"
                    // "you look so cute as a ..." was missed on 31 December 2026.
                    + "|as|like|today|tonight|with|in|when|for|even|because|cuz|omg|haha|hehe|ngl|fr|tbh|please|so|very|wanna|want|can|will|do|are|is|if|hi|hey)\\b)\\w)|(?:hi|hey|hello|bye|good ?night|gn|good ?morning) (?:beautiful|cutie|cutie ?pie|gorgeous|handsome|sexy|pretty|princess)$|my heart (?:hurts|melts|beats)|make my heart|mature for your age|not like other"),
            rule(Signal.PRESSURE, "just (?:answer|answer me|tell me|say it|do it)|(?:please )?answer (?:me|please|where|what|how)|why (?:wont|will not|not) you|if you (?:love|like|trust) me|(?:do you )?(?:not )?trust me|if you are comfortable|come on (?:please|tell)"));

    private static final Pattern REFUSAL = Pattern.compile("\\b(?:(?:it is |its )?private|none (?:of )?your (?:business|binnis|buisness|bizness)|why (?:are )?you (?:asking|want to know)|(?:i )?(?:can not|cant|will not|wont|dont want to) (?:tell|say|share|give)|(?:my )?(?:mom|mum|dad|parents) (?:say|said|says)[\\w ]*(?:cant|can not|not)|(?:not|no) (?:telling|comfortable)|not sure|maybe later|(?:just|only|rather)(?: be| stay)? friends|be friends instead|leave me alone|stop asking|dont ask)\\b");
    private static final Pattern ACCUSATION = Pattern.compile("\\b(?:you|your|he|she|hes|shes|you are|he is|she is) (?:are |is )?(?:a |such a )?(?:kidnapper|creep|creepy|pedo|pedophile|groomer|predator|stalker)\\b");
    /** Someone warning others uses the same words as the person they warn about. */
    static final Pattern WARNING = Pattern.compile("\\b(?:(?:not|no|dont|do not|stop|never|against) (?:into )?(?:e ?dat\\w*|date|dating|groom\\w*)|no (?:e ?daters|groomers|creeps)|warn(?:ing)? you|not safe|isnt safe|dont (?:share|give|trust|send|tell (?:him|her|them|people|strangers))|be safe|stay safe|who it is behind|he can (?:dox|ddos|get your)|report (?:him|her|them))\\b");
    private static final Pattern AGE_SAID = Pattern.compile("\\b(?:i am|im|am|i turned|i just turned|i will be) (?:only |just |like |almost |a )?(\\d{1,2})\\b(?! (?:blocks?|ft|feet|m away|km|min|mins|minutes?|sec|secs|seconds?|hours?|hrs?|days?|weeks?|months?|hearts?|fps|percent|diamonds?|levels?|times?|more|other|people|of|on|to|in|away|k|x|\\d+)\\b)"
            // Not "a 10 year old sister" or "5 year old water".
            + "|(?<!\\ba |\\ban |\\bthe |\\byour |\\byou are |\\bhe is |\\bshe is |\\blike )\\b(\\d{1,2}) (?:years old|yrs old|yo\\b|(?:year|yr) old$)");
    private static final Pattern AGE_ANSWER = Pattern.compile("^(?:oh |uh |uhh |um )?(\\d{1,2})(?: (?:you|and you|wbu|hbu|what about you|btw|m|f|lol))?$");
    private static final Pattern SCHOOL_DEVICE = Pattern.compile("\\b(?:my school|on (?:a|my|the) school) (?:computer|chromebook|laptop|pc)|(?:in|i am in) (?:[1-8](?:st|nd|rd|th)|elementary|middle) (?:grade|school)\\b|\\bi will be in (?:[1-9](?:st|nd|rd|th)) grade\\b|\\b(?:school computer|school chromebook)\\b");
    private static final Pattern LEAK = Pattern.compile("\\bmy (?:address|adress|adres|home address|email|e mail|phone number|number|phone|school) (?:is|:)|\\bi live (?:in|at|on) (?!(?:the|a|an|my|your|this|that|south|north|east|west|new zealand|united|saudi|sri|minecraft)\\b)[a-z]\\w+ [a-z0-9]\\w+");

    private static final Map<String, String> SLANG = Map.ofEntries(
            Map.entry("u", "you"), Map.entry("yu", "you"), Map.entry("yuo", "you"), Map.entry("yall", "you"), Map.entry("ur", "your"),
            Map.entry("youre", "you are"), Map.entry("r", "are"), Map.entry("wat", "what"), Map.entry("wut", "what"), Map.entry("wht", "what"),
            Map.entry("whats", "what is"), Map.entry("wher", "where"), Map.entry("ware", "where"), Map.entry("wheres", "where is"),
            Map.entry("pls", "please"), Map.entry("plz", "please"), Map.entry("plss", "please"), Map.entry("ples", "please"),
            Map.entry("im", "i am"), Map.entry("ill", "i will"), Map.entry("gurl", "girl"), Map.entry("grl", "girl"), Map.entry("luv", "love"),
            Map.entry("anwser", "answer"), Map.entry("awnser", "answer"), Map.entry("rel", "real"), Map.entry("naem", "name"),
            Map.entry("ages", "age"), Map.entry("oldd", "old"), Map.entry("frend", "friend"), Map.entry("frends", "friends"), Map.entry("freind", "friend"),
            Map.entry("freinds", "friends"), Map.entry("insed", "instead"), Map.entry("insted", "instead"), Map.entry("cupl", "couple"), Map.entry("cuple", "couple"),
            Map.entry("pritty", "pretty"), Map.entry("haw", "how"), Map.entry("whut", "what"), Map.entry("whuts", "what is"), Map.entry("cen", "can"), Map.entry("bee", "be"),
            Map.entry("holtel", "hotel"), Map.entry("hotle", "hotel"), Map.entry("hotell", "hotel"), Map.entry("partey", "party"), Map.entry("hose", "house"),
            Map.entry("firend", "friend"), Map.entry("snapchats", "snapchat"), Map.entry("wana", "wanna"), Map.entry("discrod", "discord"),
            Map.entry("dischord", "discord"), Map.entry("cord", "discord"), Map.entry("nd", "and"), Map.entry("rn", "right now"),
            Map.entry("buitiful", "beautiful"), Map.entry("buetiful", "beautiful"), Map.entry("beutiful", "beautiful"), Map.entry("beautifull", "beautiful"),
            Map.entry("hart", "heart"), Map.entry("herts", "hurts"), Map.entry("waht", "what"), Map.entry("gril", "girl"), Map.entry("iam", "i am"), Map.entry("ple", "please"), Map.entry("pleas", "please"),
            Map.entry("hlep", "help"), Map.entry("halp", "help"), Map.entry("hepl", "help"), Map.entry("dieing", "dying"), Map.entry("diying", "dying"),
            Map.entry("ueslis", "useless"), Map.entry("usless", "useless"), Map.entry("uesless", "useless"), Map.entry("ifeel", "i feel"), Map.entry("ifell", "i feel"),
            Map.entry("buillied", "bullied"), Map.entry("bulied", "bullied"), Map.entry("bullyed", "bullied"), Map.entry("rober", "robber"), Map.entry("robers", "robbers"));

    // ---------------------------------------------------------------- state

    private final Map<String, Player> players = new HashMap<>();
    /** Recent lines of everyone, oldest first. */
    private final Deque<Line> recent = new ArrayDeque<>();

    // ---------------------------------------------------------------- text

    private static final Pattern ADDED = Pattern.compile("([+-])['\"](.*?)['\"](?=,? *[+-]['\"]| *\\(and \\d+ more\\)| *\\[| *$)");

    /**
     * The text a player wrote, from a spy message such as {@code +'where are u', +'from', -'hi' [View]}.
     * Lines they removed are left out: those are often someone else's words.
     */
    static List<String> addedLines(String summary) {
        List<String> out = new ArrayList<>();
        Matcher m = ADDED.matcher(summary);
        boolean any = false;
        while (m.find()) {
            any = true;
            if (m.group(1).equals("+")) out.add(m.group(2));
        }
        if (!any) out.add(summary);
        return out;
    }

    /** Lowercase words without punctuation, accents, digit letters (d1sc0rd), spacing tricks (d i s c o r d) or slang. */
    static String normalize(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        // A sign with nothing but a code such as "&gf" is someone trying out colors.
        if (s.trim().matches("&\\w{0,3}")) return "";
        s = s.replaceAll("[&§][0-9a-fk-or](?=\\S)", "").replaceAll("['’`]", "");
        // Three or more single letters in a row are one spaced-out word.
        Matcher spaced = Pattern.compile("(?<![a-z0-9])[a-z0-9](?:[ ._*-][a-z0-9]){3,}(?![a-z0-9])").matcher(s);
        s = spaced.replaceAll(r -> r.group().replaceAll("[ ._*-]", ""));
        StringBuilder out = new StringBuilder();
        for (String word : s.replace('@', 'a').replaceAll("[^\\p{L}\\p{N}]+", " ").trim().split(" ")) {
            if (word.isEmpty()) continue;
            if (word.matches(".*[a-z].*") && word.matches(".*[01345].*") && !word.matches("\\d+[a-z]{1,2}")) {
                word = word.replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a').replace('5', 's');
            }
            word = word.replaceAll("([a-z])\\1{2,}", "$1");
            out.append(out.isEmpty() ? "" : " ").append(SLANG.getOrDefault(word, word));
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- analysis

    /** Takes the next sign or book edit, in order, and says whether it needs an admin's attention. */
    public synchronized Verdict accept(String playerName, String summary, long now) {
        forgetOld(now);
        Player me = players.computeIfAbsent(playerName.toLowerCase(Locale.ROOT), k -> new Player(playerName));
        List<String> lines = addedLines(summary);
        String raw = String.join(" ", lines).trim();
        String text = normalize(raw);
        // Signs cut words at the end of a line ("on a sc" + "hool"), so try that reading as well.
        String joined = lines.size() > 1 ? normalize(String.join("", lines)) : text;
        recent.addLast(new Line(me.name, now));
        if (text.isEmpty()) return Verdict.NONE;

        // Some write one sentence over several signs ("i", "love", "you").
        me.run.removeIf(s -> now - me.runAt > RUN_MS);
        String before = String.join(" ", me.run);
        String run = before.isEmpty() ? text : before + " " + text;
        me.run.addLast(text);
        me.runAt = now;
        if (me.run.size() > RUN_SIGNS) me.run.removeFirst();

        List<Player> partners = partners(me, now);
        boolean warning = WARNING.matcher(text).find();
        boolean runWarning = warning || WARNING.matcher(run).find();
        Set<Signal> found = EnumSet.noneOf(Signal.class);
        if (!warning) {
            for (Rule rule : RULES) {
                if (rule.pattern().matcher(text).find() || rule.pattern().matcher(joined).find()) found.add(rule.signal());
                else if (!runWarning && spans(rule.pattern(), run, before.length())) {
                    found.add(rule.signal());
                    raw = run;
                }
            }
        }
        // "where are you from" is the milder form of the same question.
        if (found.contains(Signal.IDENTITY)) found.remove(Signal.FROM);
        // Follow-ups only mean something after the question they push.
        if (found.contains(Signal.PRESSURE) && me.hits.isEmpty()) found.remove(Signal.PRESSURE);

        boolean newAge = readAge(me, text, now);
        if (SCHOOL_DEVICE.matcher(text).find()) me.schoolDevice = true;
        if (found.contains(Signal.AGE)) me.askedAgeAt = now;

        boolean asked = found.stream().anyMatch(s -> s.probe || s == Signal.CONTACT || s == Signal.PHOTO || s == Signal.ROMANCE);
        if (asked) {
            for (Player other : partners) {
                if (other.refusedAt > 0 && now - other.refusedAt < WINDOW_MS && !me.hits.isEmpty()
                        && me.hits.getFirst().time() < other.refusedAt) {
                    found.add(Signal.PUSHED_ON);
                    other.refusedAt = 0;
                }
            }
        }
        for (Signal signal : found) me.hits.addLast(new Hit(signal, now, raw));

        if (REFUSAL.matcher(text).find()) me.refusedAt = now;
        if (!warning && ACCUSATION.matcher(text).find() && !partners.isEmpty()) {
            partners.getFirst().hits.addLast(new Hit(Signal.ACCUSED, now, me.name + ": " + raw));
        }

        // Saying your age can turn the other player's earlier lines into something serious.
        if (newAge && isMinor(me)) {
            for (Player other : partners) {
                Verdict v = judge(other, List.of(me), now);
                if (v.flagged() && v.reason().startsWith("GROOM")) {
                    List<String> detail = new ArrayList<>();
                    detail.add(me.name + " said they are " + me.age + " while talking to " + other.name);
                    detail.addAll(v.detail());
                    return new Verdict("MINOR+" + v.reason() + ":" + other.name, detail);
                }
            }
        }
        Verdict verdict = found.isEmpty() ? Verdict.NONE : judge(me, partners, now);
        // Personal details about yourself are a safety problem no matter who asked.
        if (!verdict.flagged() && LEAK.matcher(text).find()) {
            return new Verdict("PII-LEAK", List.of(me.name + " may be sharing their own private details"));
        }
        return verdict;
    }

    /** Whether the phrase starts before {@code border} and is finished after it. */
    private static boolean spans(Pattern pattern, String text, int border) {
        Matcher m = pattern.matcher(text);
        while (m.find()) if (m.start() < border && m.end() > border) return true;
        return false;
    }

    private Verdict judge(Player who, List<Player> partners, long now) {
        Map<Signal, Integer> counts = new EnumMap<>(Signal.class);
        for (Hit hit : who.hits) counts.merge(hit.signal(), 1, Integer::sum);
        double score = 0;
        int probes = 0, goals = 0;
        for (var e : counts.entrySet()) {
            // Repeating yourself adds a little, a new kind of signal adds a lot.
            score += e.getKey().weight * (1 + 0.35 * Math.min(3, e.getValue() - 1));
            if (e.getKey().probe) probes++;
            if (e.getKey().goal) goals++;
        }

        Player minor = null;
        int gap = 0;
        for (Player p : partners) {
            if (!isMinor(p)) continue;
            if (minor == null || p.age >= 0 && (minor.age < 0 || p.age < minor.age)) minor = p;
        }
        if (minor != null && minor.age >= 0 && who.age >= 0) gap = who.age - minor.age;
        // Two kids of about the same age are a rule problem at most, not grooming.
        boolean peers = who.age >= 0 && who.age < 16 && gap < (who.age <= 13 ? 4 : 3) && (minor == null || minor.age >= 0);
        if (minor != null && !peers) score += gap >= 3 ? 4 : 2;

        List<String> detail = describe(who, minor);
        boolean refused = counts.containsKey(Signal.PUSHED_ON) || counts.containsKey(Signal.ACCUSED);
        // Two schoolkids whose ages aren't known: only digging for details makes it more than e-dating.
        boolean classmates = minor != null && minor.age < 0 && who.age < 0 && who.schoolDevice;
        if (goals > 0 && !peers && score >= 4 && (probes > 0 || minor != null && !classmates || refused)) {
            boolean high = score >= 8 && !(classmates && !refused) && (minor != null || refused || probes + goals >= 3);
            return new Verdict(high ? "GROOM!" : "GROOM?", detail);
        }
        if (counts.containsKey(Signal.INTIMATE)) return new Verdict("INTIMATE", detail);
        // Flirting is part of e-dating, and against the rules at any age.
        if (counts.containsKey(Signal.ROMANCE) || counts.containsKey(Signal.FLATTERY)) return new Verdict("E-DATE", detail);
        if (counts.containsKey(Signal.PHOTO) || counts.containsKey(Signal.MEETUP)) return new Verdict("CONTACT", detail);
        if (counts.containsKey(Signal.SECRECY) && (probes > 0 || goals > 1)) return new Verdict("SECRECY", detail);
        // Digging for personal details: persistent, or after being told no.
        if (probes >= 2 && score >= 4 || refused && probes > 0) return new Verdict("PROBING", detail);
        // One "come to my house" is someone showing a build; different invites in a row are worth a look, and so is one with an offer.
        long invites = who.hits.stream().filter(h -> h.signal() == Signal.INVITE).map(Hit::quote).distinct().count();
        if (invites >= 2 || invites == 1 && counts.containsKey(Signal.LURE)) return new Verdict("INVITE?", detail);
        return Verdict.NONE;
    }

    private static List<String> describe(Player who, Player minor) {
        List<String> out = new ArrayList<>();
        if (minor != null) {
            out.add(who.name + (who.age >= 0 ? " (says " + who.age + ")" : "") + " with " + minor.name
                    + (minor.age >= 0 ? " (says " + minor.age + ")" : " (on a school device)"));
        } else if (who.age >= 0) {
            out.add(who.name + " says they are " + who.age);
        }
        Collection<String> seen = new LinkedHashSet<>();
        for (Hit hit : who.hits) seen.add(hit.signal().text + ": \"" + hit.quote() + "\"");
        List<String> all = new ArrayList<>(seen);
        out.addAll(all.subList(Math.max(0, all.size() - 8), all.size()));
        return out;
    }

    private static boolean isMinor(Player p) {
        return p.age >= 0 ? p.age < 16 : p.schoolDevice;
    }

    /** The age in "im 12" on normalized text, or -1. */
    static int ageSaid(String text) {
        Matcher said = AGE_SAID.matcher(text);
        return said.find() ? Integer.parseInt(said.group(1) != null ? said.group(1) : said.group(2)) : -1;
    }

    /** Reads "im 12", or a bare "12" right after someone asked. */
    private boolean readAge(Player me, String text, long now) {
        int age = ageSaid(text);
        if (age < 0) {
            Matcher answer = AGE_ANSWER.matcher(text);
            if (answer.matches()) {
                for (Player other : players.values()) {
                    // Often people ask and then give their own age, so the asker counts too.
                    if (other.askedAgeAt > 0 && now - other.askedAgeAt < ANSWER_MS) age = Integer.parseInt(answer.group(1));
                }
            }
        }
        if (age < 5 || age > 70) return false;
        me.age = age;
        return true;
    }

    /**
     * Who a player is probably talking to, most likely first. Spy messages don't say which sign was
     * edited, so this goes by who keeps answering whom within a couple of minutes.
     */
    private List<Player> partners(Player me, long now) {
        Map<String, Integer> toMe = new HashMap<>();
        Map<String, Integer> fromMe = new HashMap<>();
        Map<String, Long> lastLine = new HashMap<>();
        long myLast = 0;
        Set<String> answeredMe = new LinkedHashSet<>();
        for (Line line : recent) {
            if (line.player().equals(me.name)) {
                for (var e : lastLine.entrySet()) {
                    if (line.time() - e.getValue() <= REPLY_MS && e.getValue() > myLast) fromMe.merge(e.getKey(), 1, Integer::sum);
                }
                myLast = line.time();
                answeredMe.clear();
            } else {
                if (myLast > 0 && line.time() - myLast <= REPLY_MS && answeredMe.add(line.player())) toMe.merge(line.player(), 1, Integer::sum);
                lastLine.put(line.player(), line.time());
            }
        }
        List<String> names = new ArrayList<>(toMe.keySet());
        // On a busy server two exchanges can be a coincidence.
        names.removeIf(n -> toMe.get(n) < 3 || fromMe.getOrDefault(n, 0) < 3);
        names.sort((a, b) -> Integer.compare(toMe.get(b) + fromMe.get(b), toMe.get(a) + fromMe.get(a)));
        List<Player> out = new ArrayList<>();
        if (names.isEmpty()) return out;
        int best = toMe.get(names.getFirst()) + fromMe.get(names.getFirst());
        for (String name : names) {
            // Bystanders who happen to edit signs at the same time line up far less often.
            if (toMe.get(name) + fromMe.get(name) < best * 0.6) break;
            Player p = players.get(name.toLowerCase(Locale.ROOT));
            if (p != null) out.add(p);
        }
        return out;
    }

    private void forgetOld(long now) {
        while (!recent.isEmpty() && now - recent.getFirst().time() > WINDOW_MS) recent.removeFirst();
        Set<String> active = new LinkedHashSet<>();
        for (Line line : recent) active.add(line.player().toLowerCase(Locale.ROOT));
        players.entrySet().removeIf(e -> {
            Player p = e.getValue();
            p.hits.removeIf(h -> now - h.time() > WINDOW_MS);
            // Ages are worth remembering for the whole session.
            return !active.contains(e.getKey()) && p.hits.isEmpty() && p.age < 0 && !p.schoolDevice;
        });
    }
}
