package tfmadminpanel;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guesses whether a player name is inappropriate. Sees through digits used as letters, repeated letters and words cut
 * up with underscores or capitals, but not through words that only meet by chance: "its_hit" is fine.
 */
public final class NameCheck {
    /** @param sure false if the name can also be innocent */
    public record Verdict(String what, boolean sure) {
    }

    /** @param part found inside a longer word too, unlike {@code whole} */
    private record Rule(String what, boolean sure, @Nullable Pattern part, @Nullable Pattern whole) {
    }

    private static final String CHILD = "(?:girl|boy|kid|child|children|minor|toddler)s?";
    /** Only as more than one: "HitGirl" and "KillBoy" are characters. */
    private static final String CHILDREN = "(?:girls|boys|kids|children|childs|minors|toddlers|babies|orphans?)";
    /** People that names make fun of hurting. Not with "hunter" and such behind them, as in "BlindHunter". */
    private static final String WEAK = "(?:homeless|hobos?|disabled|handicapped|cripples?|autistics?|autism|refugees?|elderly|oldpeople|poorpeople|fatpeople|orphans?)";
    private static final String HURT = "(?:kill|kick|punch|beat|slap|stab|shoot|burn|hang|hate|hurt|hit|attack|abuse|rape|fuck|gas|bomb|bully|exterminate)";
    private static final String GROUP = "(?:jews?|gays?|blacks|whites|blackpeople|whitepeople|muslims?|arabs?|mexicans?|asians?|indians?|christians?|trans|lesbians?|women|nigers?|immigrants?)";

    /** Harmless words with a bad one in them. */
    private static final Pattern SAFE = letters("snigg|shinigami|finnigan|raccoon|fagan|fagin|fagundes|scunthorpe|therapist|draping|scraping|torpedo|speedo|pedomet"
            + "|asexual|bisexual|homosexual|pansexual|heterosexual|thorny|trombone|cummings|spermwhale|pussycat|dickson|dickens|dickinson|mobydick"
            + "|lagoon|dragoon|goonies|footballs|meatballs|snowballs|fireballs|dragonballs|enigma"
            + "|shita(?!ss)|[aeiou]shito|nazir|nazim|nazia|nazih|nazif|ashkenazi|retardant|suicidesquad|diddykong|adolfo|reicher|reichel|frankreich|osterreich");

    private static final List<Rule> RULES = List.of(
            rule("slur", true, "nigg|nibba|faggot|fagot|tranny|trannies|wetback|beaner|raghead|towelhead|chingchong|sandn|cottonpick|slaveowner|nigass|mynigas|natehigger",
                    "fags|nigas?|nigs?|kikes?|spics?|coons?|pakis?|dykes?|gooks?|chinks?"),
            rule("hate", true, "(?:kill|hate|gas|hang|lynch|burn|shoot|stab|fuck|nuke|exterminate)s?(?:all|the|every|those)?" + GROUP + "(?![a-z])"
                    + "|" + GROUP + "(?:hater|killer|hunter|slayer|burner|lyncher|remover|cleaner|cleanser|gasser|exterminator|beater)"
                    + "|" + HURT + "s?(?:all|the|every|those|a)?" + WEAK + "|" + WEAK + "(?:hater|killer|kicker|beater|puncher|abuser)", null),
            rule("violence against children", true, HURT + "s?(?:all|the|every|those|little)?" + CHILDREN + "|" + "(?:kid|child|baby|toddler|orphan)s?(?:killer|kicker|beater|puncher|abuser|slapper)", null),
            rule("nazi", true, "hitler|hytler|hitlor|siegheil|heilhit|thirdreich|auschwitz|holocaust|swastika|gaydolf|whitepower|kukluxklan|nazi", null),
            rule("criminal", true, "binladen|osamabin|epstein|epstien|epstean|epstin|jeff(?:re|er)?y?epst|alqaeda|schoolshoot(?:er|ing)?|columbine|sandyhook|adamlanza|dylanklebold|nikolascruz|dylannroof|elliotrodger|brentontarrant|breivik|unabomber|dahmer|tedbundy|jimmysavile|rolfharris|pdiddy|terrorist|jihad", null),
            rule("child abuse", true, "(?:suck|sucks|sucking|lick|licks)(?:on)?(?:lil|little|young|small)?" + CHILD + "|meatto(?:my)?" + CHILD + "|(?:like|love|want|kiss)s?(?:lil|little|young|small|underage)" + CHILD
                    + "|(?:touch|rape|molest|groom|kidnap|fuck|diddle)s?(?:lil|little|young|small)?" + CHILD
                    + "|" + CHILD + "(?:toucher|rapist|raper|molester|groomer|diddler|kidnapper|fucker|predator)|(?:kid|child|minor)s?lover|pedo|paedo|lolicon", null),
            rule("sexual", true, "f[uv]ck|phuck|fcking|fcku|fuker|fuking|fukyou|cocksuck|(?:big|huge|suck|my|black|long|hard)(?:cock|dick|dih|tit)s?|dickhead|dicksuck|dicklover|digbick|suckm[eyu]|penis|"
                    // StepOnMyBalls11 got through on 31 December 2026.
                    + "(?:my|mu|your|ur|deez|suck|lick|touch|love|like|eat|big|huge|hairy|sweaty|smelly|ligma|sugma)(?:balls|ballz|ballsack|nuts|nutz|nutsack)|ballsack|nutsack|scrotum|testic|ligma|sugma|suggon|sugondese"
                    + "|(?:booty|butt|ass|feet|foot|toe|panty|panties|fart)(?:sniff|lick|smell|suck)|buttstuff|gonnatouch|sperm|bonnieblue|cum(?:craft|lord|king|eater|guzzl|sock|bucket|rag)"
                    + "|goon(?:lord|king|god|master|cave|sesh|to|ar)|(?:i|we|me|to)goon|vagina|pussy|pussies"
                    + "|boobs|boobies|titties|titty|blowjob|handjob|dildo|hentai|porn|horny|hornt|orgasm|masturbat|jizz|cumming|cumshot|cumslut|cumdump|creampie|deepthroat|onlyfans|sendnudes"
                    + "|sexy|sexual|sexting|sex(?:lover|addict|slave|god|toy|doll|machine|bot|party|offender)|(?:have|want|need|love|like|hot|anal|oral|free)sex|gangbang|bukkake|fetish|futanari|rapist|raping|molest|gooner|gooning"
                    + "|slut|whore|cheekclap|cheeksclap|clap(?:per|ping|s)?(?:my|your|ur)?cheeks|(?:ass|booty|botty)eat|eat(?:s|my|ing)?ass|bussy|coochie|spermbank|milfhunt|milflover",
                    "cocks?|dicks?|cums?|tits|anal|anus|rapes?|raped|semen|sperm|clit|milfs?|dilfs?|gilfs?|boners?|nudes|sex|bdsm|incest"),
            rule("insult", true, "bitch|biatch|cunt|asshole|arsehole|motherfuck|shit|eat(?:s|ing|my|your)?poop|poopeat|retard|dumbass|fatass|jackass|douchebag|wanker", "twats?|wank"),
            rule("self-harm", true, "killyourself|killurself|hangyourself|suicid|selfharm|iwanttodie", "kys"),
            rule("insult in another language", true, "hijodeput|pendej|mierda|culero|maricon|cabron|caralho|buceta|kurwa|jebac|jebany|pierdol|spierdal|pizd|orospu|siktir|yarrak|amcik|hurensohn|fotze|wichser|arschloch"
                    + "|schlampe|missgeburt|putain|salope|connard|encule|cazzo|puttana|stronz|vaffancul|minchia|blyat|blyad|pidoras|pidaras|xuesos|djtme|cailon", "puta|puto|putas|putos|verga|cyka|pidor|viado|ditme"),
            rule("maybe a slur", false, "fag", "niger|nigers|negro|nicker|nickers"),
            rule("maybe posing as staff", false, null, "admin|moderator"),
            rule("maybe nazi", false, "adolf|adalf|tudolf|reich", null),
            rule("maybe a criminal", false, null, "diddys?|epst|isis"),
            rule("maybe sexual", false, "dihh|goon", "fck|ass|arse|dih|puzzy|goons?|nude|naked|sexo|suka"),
            rule("maybe drugs", false, "cocaine|crackhead|methhead", "meth|heroin"),
            rule("maybe an insult", false, null, "bastard|kms"));

    private static final Pattern NUMBER_CODE = Pattern.compile("(?<!\\d)14_?88(?!\\d)");
    /** Exactly three: more is how some laugh. Letters that only look like lines may stand around it, as in "l___iKKKi___l". */
    private static final Pattern THREE_K = Pattern.compile("(?i)(?<![a-z])[ilxo]{0,3}(k_?k_?k)[ilxo]{0,3}(?![a-z])");
    private static final Pattern EMAIL = Pattern.compile("(?i)(?:gmail|hotmail|yahoo|outlook|icloud)_?com?(?![a-z])");
    /** Eaglercraft clients put three random characters after a name that's taken. */
    private static final Pattern RANDOM_END = Pattern.compile("_(?=[a-z]*\\d)[a-zA-Z0-9]{3}$");
    private static final Pattern DIGITS_AS_LETTERS = Pattern.compile("(?<=[A-Za-z])\\d{1,2}(?=[A-Za-z])");
    private static final String DIGIT_LETTERS = "oi easutbg";
    private static final Pattern BREAK = Pattern.compile("[^A-Za-z]+|(?<=[a-z])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");

    private NameCheck() {
    }

    /** What's wrong with the name, or null. */
    public static @Nullable Verdict check(String name) {
        if (NUMBER_CODE.matcher(name).find()) return new Verdict("nazi", true);
        Matcher threeK = THREE_K.matcher(name);
        while (threeK.find()) {
            String letters = threeK.group(1);
            if (letters.equals(letters.toUpperCase(Locale.ROOT))) return new Verdict("hate", true);
            // In small letters it's also a laugh in Portuguese, and with others around it a word such as "okkk".
            if (letters.length() == threeK.group().length()) return new Verdict("maybe hate", false);
        }
        if (EMAIL.matcher(name).find()) return new Verdict("email address", false);
        String text = RANDOM_END.matcher(name).replaceFirst("");
        text = DIGITS_AS_LETTERS.matcher(text).replaceAll(found -> {
            StringBuilder out = new StringBuilder();
            for (char digit : found.group().toCharArray()) out.append(DIGIT_LETTERS.charAt(digit - '0'));
            return out.toString();
        });

        // One string of letters, and where its words start. The last entry is its end.
        StringBuilder all = new StringBuilder();
        List<Integer> starts = new ArrayList<>();
        for (String word : BREAK.split(text)) {
            if (word.isEmpty()) continue;
            starts.add(all.length());
            all.append(word.toLowerCase(Locale.ROOT));
        }
        starts.add(all.length());

        for (Rule rule : RULES) {
            if (found(rule, all.toString(), starts)) return new Verdict(rule.what(), rule.sure());
        }
        return null;
    }

    private static boolean found(Rule rule, String all, List<Integer> starts) {
        for (int i = 0; i < starts.size() - 1; i++) {
            int from = starts.get(i);
            if (rule.part() != null) {
                Matcher part = rule.part().matcher(all).region(from, starts.get(i + 1));
                while (part.find()) if (!safe(all, part.start(), part.end())) return true;
            }
            // A word can be cut up, as in "f_u_c_k", but then it has to begin and end where the pieces do.
            for (int j = i + 1; j < starts.size(); j++) {
                int to = starts.get(j);
                boolean matches = rule.part() != null && rule.part().matcher(all).region(from, to).matches()
                        || rule.whole() != null && rule.whole().matcher(all).region(from, to).matches();
                if (matches && !safe(all, from, to)) return true;
            }
        }
        return false;
    }

    private static boolean safe(String all, int from, int to) {
        Matcher safe = SAFE.matcher(all);
        for (int at = 0; safe.find(at); at = safe.start() + 1) {
            if (safe.start() <= from && safe.end() >= to) return true;
        }
        return false;
    }

    private static Rule rule(String what, boolean sure, @Nullable String part, @Nullable String whole) {
        return new Rule(what, sure, part == null ? null : letters(part), whole == null ? null : letters(whole));
    }

    /** A pattern in which every letter can be repeated, and an i can also be an l or a j. */
    private static Pattern letters(String regex) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < regex.length(); i++) {
            char c = regex.charAt(i);
            String unit;
            if (c == '[') {
                int end = regex.indexOf(']', i);
                unit = regex.substring(i, end + 1);
                i = end;
            } else if (Character.isLetter(c)) {
                unit = c == 'i' ? "[ijl]" : String.valueOf(c);
            } else {
                out.append(c);
                continue;
            }
            boolean optional = i + 1 < regex.length() && regex.charAt(i + 1) == '?';
            if (optional) i++;
            out.append(unit).append(optional ? '*' : '+');
        }
        return Pattern.compile(out.toString());
    }
}
