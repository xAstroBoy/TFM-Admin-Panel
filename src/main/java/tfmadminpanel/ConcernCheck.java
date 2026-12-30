package tfmadminpanel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Finds signs and books of someone who may need help, or that a person should look at: self-harm, emergencies, sadness and
 * bullying, someone who feels cornered, accusations, hate, very young players and players posing as staff.
 * Free of Minecraft types, so logs can be replayed through it.
 *
 * <p>Many of these turn out to be jokes. They're still flagged: a flag is a reason to look, never proof.
 */
public final class ConcernCheck {
    /** @param tag short, for the row; {@code detail} explains it. */
    public record Found(String tag, String detail) {
    }

    /** @param staffToo whether it also counts when staff write it. Their signs explain rules with the same words. */
    private record Rule(String tag, String what, boolean staffToo, Pattern pattern) {
    }

    private record Last(String text, long time) {
    }

    /** Signs of one player this close together may be one sentence. */
    private static final long RUN_MS = 20_000L;
    /** Younger than this is worth knowing by itself. */
    private static final int YOUNG = 13;

    private static final String VERY = "(?:(?:so|very|really|just|such|kinda|always|feeling|still|too) )*";
    private static final String FAMILY = "(?:mom|mum|mommy|mama|dad|daddy|papa|sister|brother|sis|bro|grandma|grandpa|granny|parents?|baby)";
    private static final String PEOPLE = "(?:people?|peopl|pple|ppl|kids|every ?(?:one|body)|they|you all|all of (?:you|them)|(?:the )?whole (?:school|class|server))";
    private static final String GROUP = "(?:jews?|muslims?|islam|christians?|hindus?|arabs?|israel|israelis?|palestine|palestinians?|gaza|gays?|lesbians?|trans|blacks?|whites?|asians?|mexicans?|indians?|india|pakistan|turks?|turkey|turkish|russians?|russia|ukraine|ukrainians?|chinese|china|americans?|america|usa|immigrants?)";
    private static final String FAITH = "(?:muslim|christian|jewish|hindu|sikh|buddhist|catholic|arab|turkish|israeli|palestinian|black|gay|trans)";

    /** Matched on normalized text, see {@link GroomDetector#normalize}. */
    private static final List<Rule> RULES = List.of(
            rule("SELF-HARM", "may want to hurt themselves", true, "(?<!you |guys |they |he |she )(?:want to|wanna|rather|wish i (?:was|were|could)) (?:just )?(?:die|be dead|dead|end it(?: all)?|disappear forever)|(?:kill|killing|hurt|hurting|cut|cutting|harm|hang) my ?self"
                    // "/suicide" is a command.
                    + "|(?<!do |use |type |^)suicid(?:e|al)(?! squad)|end my life|no reason to live|(?:do not|dont|don t) (?:want to|wanna) (?:live|be alive|exist|be here) ?(?:anymore|any more)|better off (?:without me|dead)|my last words|to boddah"
                    + "|je veux mourir|quiero morir|voglio morire|ich will sterben|quero morrer|olmek istiyorum"),
            rule("EMERGENCY", "may be a real emergency", false, FAMILY + " (?:is |are )?" + VERY + "(?:dying|dead|not breathing|bleeding|unconscious|hurting me|hits? me|beats? me|hitting me|beating me)|(?:she|he|they|someone|somebody) (?:is |are )?" + VERY + "(?:dying|not breathing|bleeding)|help (?:please |me )*(?:(?:it is|with|for) )?my " + FAMILY + "|(?:robber|burglar)s? (?:is|are|in|at|broke|came)|(?:being|been|getting|got) (?:kidnapped|abused)|(?:cant|can not) breathe"),
            rule("SAD", "sounds sad, or bullied", true, "i am " + VERY + "(?:a )?(?:sad|depressed|crying|lonely|useless|worthless|unwanted|heartbroken|failure|nobody|(?:bad|terrible|horrible|awful) (?:person|friend))(?! (?:to (?:say|hear|see)|that))|i (?:feel|felt)(?: like(?: i am)?)? " + VERY + "(?:sad|useless|alone|empty|lonely|worthless|left out|unwanted|(?:a )?(?:burden|nobody|crap|shit|trash|garbage))|(?:i )?hate (?:my ?self|my life)|cry(?:ing)? (?:my ?self )?to sleep"
                    + "|" + PEOPLE + " " + VERY + "(?:all |really )?hates? me|no ?(?:one|body) (?:likes|loves|wants|cares about|talks to|plays with) me|(?:being|been|get|gets|getting|got) bull(?:ied|yed)|bull(?:y|ies|ying) me"
                    + "|i am (?:\\w+ ){0,2}(?:useless|worthless)"
                    // Normalizing makes "are" of an r by itself.
                    + "|(?:lost|rip|(?:r|are) i p)(?:\\w+ ){0,5}(?:innocence|childhood)"
                    + "|je suis (?:(?:si|tellement|telment|tellment|vraiment|trop|tres) )*(?:une? )?(?:mauvaise?|triste|horrible|nulle?)|je me deteste|estoy (?:muy |tan )?triste|me odio|sono (?:molto |cosi |tanto )?triste|mi odio|ich bin (?:so |sehr )?traurig|ich hasse mich|estou (?:muito |tao )?triste|eu me odeio"),
            rule("UPSET", "is refusing something, or feels cornered", true, "(?:can not|cant|can t|will not|wont|do not|dont|never) accept (?:this|that)|no i am (?:a |an )?" + FAITH + "|(?:please )?leave (?:me|us) alone|(?:stop|quit) (?:bullying|harassing|stalking|following|touching|threatening|scaring) (?:me|us)|(?:making|make|makes) me (?:" + VERY + ")?uncomfortable|you (?:are )?scar(?:e|ing) me|against my (?:religion|faith|god)"),
            rule("CREEP", "calls someone a creep or worse", false, "(?:you|your|he|she|they|hes|shes|theyre|that guy|this guy)(?: (?:are|is))? (?:(?:a|an|such|so|just|really|the|total) )*(?:creep|creepy|creeps|pedo|pedos|pedophile|groomer|predator|stalker|rapist|kidnapper)(?! ?(?:er|mask|noise|sound))|(?:is|are|was) (?:grooming|stalking) (?:me|her|him|them|kids)"),
            rule("HATE", "is against a people, faith or country", false, "(?:fuck|fck|fuk|kill|hate|gas|bomb|nuke|death to|down with|die)(?: all)?(?: (?:the|you|those|these|every))? " + GROUP),
            rule("STAFF?", "says they are staff, without a rank", false, "i am (?:also |now |actually )?(?:(?:a|an|the) )?(?:(?:real|super|senior|head|new) )?(?:admin|administrator|mod|moderator|owner|staff|developer|executive)(?! (?:of|for|in|on|at))"));

    /** Anywhere these are someone telling others what to do, not something that happens. */
    private static final Pattern ADVICE = Pattern.compile("\\b(?:if (?:you|someone|anyone|somebody)|tell an? (?:admin|parent|teacher|adult)|real admins?|not allowed|(?:you|they) (?:will|get) (?:be )?banned|rules?|report)\\b");
    /** On plain text, since normalizing reads digits inside of words as letters. */
    private static final Pattern CALL = Pattern.compile("^\\W*911\\W*$|\\bcall(?:ing)?\\W*(?:for\\W+|the\\W+|an\\W+)*(?:911|999|112|cops|police|ambulance)");
    private static final Pattern HELP = Pattern.compile("^(?:please )?help(?: help)*(?: me)?(?: please)?$");

    private final Map<String, Last> last = new HashMap<>();

    /**
     * Takes a player's next sign or book. It may finish what they began on the sign before.
     *
     * @param staff whether the server shows a staff rank for them
     */
    public synchronized List<Found> accept(String player, boolean staff, List<String> lines, long now) {
        last.values().removeIf(l -> now - l.time() > RUN_MS);
        String text = String.join(" ", lines);
        Last before = last.put(player.toLowerCase(Locale.ROOT), new Last(text, now));
        List<Found> found = check(staff, lines);
        if (!found.isEmpty() || before == null || !check(staff, List.of(before.text())).isEmpty()) return found;
        // The pieces alone may mean something that both together don't, so this is only for what neither says.
        return check(staff, List.of(before.text() + " " + text));
    }

    static List<Found> check(boolean staff, List<String> lines) {
        String raw = String.join(" ", lines).trim();
        String text = GroomDetector.normalize(raw);
        // Signs cut words at the end of a line ("bul" + "lied"), so try that reading as well.
        String joined = lines.size() > 1 ? GroomDetector.normalize(String.join("", lines)) : text;
        List<Found> out = new ArrayList<>();
        if (text.isEmpty()) return out;
        String quote = ": \"" + (raw.length() > 120 ? raw.substring(0, 120) + "..." : raw) + "\"";
        boolean advice = ADVICE.matcher(text).find() || GroomDetector.WARNING.matcher(text).find();
        for (Rule rule : RULES) {
            if (staff && !rule.staffToo() || advice && !rule.tag().equals("SELF-HARM")) continue;
            if (rule.pattern().matcher(text).find() || rule.pattern().matcher(joined).find()) out.add(new Found(rule.tag(), rule.what() + quote));
        }
        if (!staff && !advice && out.stream().noneMatch(f -> f.tag().equals("EMERGENCY")) && CALL.matcher(raw.toLowerCase(Locale.ROOT)).find()) {
            out.add(new Found("EMERGENCY", "asks for the police or an ambulance" + quote));
        }
        if (!staff && out.isEmpty() && HELP.matcher(text).matches()) out.add(new Found("HELP?", "asks for help without saying why" + quote));
        int age = GroomDetector.ageSaid(text);
        if (!staff && !advice && age >= 5 && age < YOUNG) out.add(new Found("AGE " + age, "says they are " + age + quote));
        return out;
    }

    private static Rule rule(String tag, String what, boolean staffToo, String regex) {
        return new Rule(tag, what, staffToo, Pattern.compile("\\b(?:" + regex + ")\\b"));
    }
}
