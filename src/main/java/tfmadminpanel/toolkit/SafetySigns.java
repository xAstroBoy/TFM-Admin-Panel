package tfmadminpanel.toolkit;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Unit;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.entity.SignText;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Written signs with the server's rules, against e-dating and giving away personal details, and for places such as an arena,
 * one by one or as a whole wall.
 *
 * <p>They are waxed: nobody can rewrite them, and the game doesn't open the editor when one is placed. A line has to fit
 * in 90 pixels, or the game cuts it off.
 */
public final class SafetySigns {
    /** In the custom_data of an item that builds a wall: the id of the group. The name is from when Infinity Item Editor made them. */
    private static final String WALL_KEY = "iie_sign_wall";

    /**
     * @param glow the dye the text glows in, which gives it an outline in a dark shade
     */
    record Sign(String title, DyeColor glow, List<String> lines) implements TfToolkit.Entry {
        @Override
        public String name() {
            return title;
        }

        @Override
        public ItemStack stack(int color) {
            ItemStack stack = new ItemStack(Items.DARK_OAK_SIGN);
            Toolkit.name(stack, String.format("&#%06X&l%s", color, title));
            SignText text = text();
            stack.set(DataComponents.SIGN_TEXT_FRONT, text);
            stack.set(DataComponents.SIGN_TEXT_BACK, text);
            stack.set(DataComponents.WAXED, Unit.INSTANCE);
            return stack;
        }

        SignText text() {
            List<Component> messages = new ArrayList<>();
            for (String line : lines) messages.add(Toolkit.text(line));
            return new SignText(List.copyOf(messages), List.copyOf(messages), glow, true);
        }
    }

    /** The item that builds all signs of a group at once: a hanging or standing sign, each wall in another wood. */
    record Wall(String id, String name, int color, int signs) implements TfToolkit.Entry {
        @Override
        public ItemStack stack(int section) {
            String icon = switch (id) {
                case "rules" -> "bamboo_hanging_sign";
                case "warnings" -> "mangrove_hanging_sign";
                case "truth" -> "acacia_hanging_sign";
                case "real" -> "crimson_hanging_sign";
                case "private" -> "warped_hanging_sign";
                // No wood is green, so this one is pink.
                case "help" -> "cherry_hanging_sign";
                case "welcome" -> "birch_hanging_sign";
                case "griefed" -> "jungle_hanging_sign";
                case "commands" -> "pale_oak_hanging_sign";
                case "contest" -> "oak_hanging_sign";
                case "keepout" -> "spruce_hanging_sign";
                case "tricks" -> "acacia_sign";
                case "kind" -> "cherry_sign";
                case "coins" -> "bamboo_sign";
                case "shop" -> "oak_sign";
                case "building" -> "jungle_sign";
                case "names" -> "crimson_sign";
                case "spleef" -> "pale_oak_sign";
                case "hide" -> "spruce_sign";
                case "parkour" -> "birch_sign";
                case "event" -> "dark_oak_sign";
                case "city" -> "warped_sign";
                case "redstone" -> "mangrove_sign";
                default -> "dark_oak_hanging_sign";
            };
            ItemStack stack = new ItemStack(TfToolkit.item(icon, Items.DARK_OAK_HANGING_SIGN));
            Toolkit.name(stack, String.format("&#%06X&l%s", color, name));
            CompoundTag data = new CompoundTag();
            data.putString(WALL_KEY, id);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            stack.set(DataComponents.LORE, new ItemLore(List.of(
                    lore("Builds a wall with all " + signs + " signs at once", ChatFormatting.GRAY),
                    lore("Right-click the ground: a new wall" + (id.equals("rules") ? ", signs on both sides" : ""), ChatFormatting.DARK_GRAY),
                    lore("Right-click a wall: the signs go on that wall", ChatFormatting.DARK_GRAY),
                    lore("Breaks what's in the way, but never chests and the like", ChatFormatting.DARK_GRAY))));
            return stack;
        }
    }

    /** The item that takes down a wall built by one of the others. */
    record Remover() implements TfToolkit.Entry {
        /** In place of a group's id. */
        static final String ID = "remove";

        @Override
        public String name() {
            return "Wall Remover";
        }

        @Override
        public ItemStack stack(int color) {
            ItemStack stack = new ItemStack(Items.NETHERITE_PICKAXE);
            Toolkit.name(stack, "&#FF6B5E&l" + name());
            CompoundTag data = new CompoundTag();
            data.putString(WALL_KEY, ID);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            stack.set(DataComponents.LORE, new ItemLore(List.of(
                    lore("Takes down a sign wall you built", ChatFormatting.GRAY),
                    lore("Right-click any part of it", ChatFormatting.DARK_GRAY),
                    lore("Only removes what the builder placed, nothing else", ChatFormatting.DARK_GRAY),
                    lore("Stops when you hold another item", ChatFormatting.DARK_GRAY))));
            return stack;
        }
    }

    static boolean isRemover(ItemStack held) {
        return id(held).equals(Remover.ID);
    }

    /**
     * Signs that belong together, in reading order, five to a row on a wall.
     *
     * @param wallName the item that builds them all, or null if they're only part of another group's wall
     */
    record Group(String id, String title, int color, String box, @Nullable String wallName, List<Sign> signs) {
        /** What goes on the wall. The rules have more than fits in a shulker box, so their last row is a section of its own. */
        List<Sign> onWall() {
            if (this != RULES) return signs;
            List<Sign> all = new ArrayList<>(signs);
            all.addAll(TIPS.signs());
            return all;
        }

        TfToolkit.Section section() {
            return new TfToolkit.Section(title, color, box, List.copyOf(signs));
        }
    }

    /** The warnings against e-dating as the text of a sign's side, for putting them on a sign that's already there. */
    public static List<SignText> datingWarnings(boolean hanging) {
        return (hanging ? NARROW_WARNINGS : WARNINGS.signs()).stream().map(Sign::text).toList();
    }

    /** The items that build the walls. */
    static TfToolkit.Section walls() {
        List<TfToolkit.Entry> walls = new ArrayList<>();
        for (Group group : GROUPS) {
            if (group.wallName() != null) walls.add(new Wall(group.id(), group.wallName(), group.color(), group.onWall().size()));
        }
        walls.add(new Remover());
        return new TfToolkit.Section("Sign walls", 0xFFD700, "yellow", List.copyOf(walls));
    }

    /** The two single signs that stay when the others are hidden: how to report, and not to answer creeps. */
    static TfToolkit.Section essentials() {
        return new TfToolkit.Section(TIPS.title(), TIPS.color(), TIPS.box(),
                HELP.signs().stream().filter(sign -> sign.title().equals("USE /REPORT") || sign.title().equals("CREEPY SIGN?")).map(TfToolkit.Entry.class::cast).toList());
    }

    private static final String RED ="&#FF3B30", PALE = "&#FFD9D6", ORANGE = "&#FF9F0A", CREAM = "&#FFEBC8", YELLOW = "&#FFE620", ICE = "&#D6F0FF",
            VIOLET = "&#C77DFF", LILAC = "&#F0E0FF", GREEN = "&#5CE65C", MINT = "&#E0FFE0";

    private static final Group WARNINGS = new Group("warnings", "E-dating warning signs", 0xFF3B30, "red", "E-Dating Warning Wall", List.of(
            red("NO E-DATING", "This is a game,", "not a dating app.", RED + "&lSTOP."),
            red("NOBODY HERE", RED + "&lIS YOUR DATE", "You have no idea", "who they are."),
            red("THINK FIRST", "That \"cute\" name", "could be a child.", RED + "&lWalk away."),
            red("HOW OLD R U?", "Why do you need", "to know that?", RED + "&lStop asking."),
            red("SEND A PIC?", "No. Asking for", "photos gets you", RED + "&lreported."),
            red("THEY'RE A KID?", "Then walk away.", "No excuses.", RED + "&lNone."),
            red("GROOMING", "= tricking kids.", "A real crime.", RED + "&lReal prison."),
            red("NO GF / BF ADS", "Creeps look", "for them, and", RED + "&lthey answer."),
            red("\"JUST ONLINE\"", "The harm is real.", "Some kids carry", RED + "&lit for life."),
            red("LAST WARNING", "Admins are here.", "Keep flirting,", RED + "&lyou're out.")));

    /** For hanging signs, which only have 60 pixels a line. */
    private static final List<Sign> NARROW_WARNINGS = List.of(
            red("NO", RED + "&lE-DATING", "It's a game.", RED + "&lSTOP."),
            red("KIDS", "play here.", "No dating.", RED + "&lStop it."),
            red("HOW OLD?", "Don't ask.", "Don't tell.", RED + "&lSTOP."));

    private static final Group TRUTH = new Group("truth", "E-dating truth signs", 0xFF9F0A, "orange", "E-Dating Truth Wall", List.of(
            orange("THE TRUTH", ORANGE + "&lOF E-DATING", "Kids get hurt", RED + "&levery day."),
            orange("WHO IS IT?", "Could be 14.", "Could be 45.", RED + "&lYou can't tell."),
            orange("A SKIN", ORANGE + "&lIS NOT A FACE", "Anyone can wear", "any skin."),
            orange("\"I'M 13 TOO\"", "Anyone can type", "that. Adults", RED + "&ldo type that."),
            orange("SO NICE...", "First kind words,", "then secrets.", RED + "&lIt's grooming."),
            orange("\"DON'T TELL\"", "Secrets keep you", "alone with them.", RED + "&lSo tell."),
            orange("\"ADD ME\"", "They want you", "alone, far from", RED + "&lany help."),
            orange("ONE PIC", "Strangers can", "pass it around", RED + "&lfor years."),
            orange("THEN: THREATS", "\"Send more, or", "everyone sees", "this one.\""),
            orange("FREE GIFTS", "aren't free.", "They will want", "something back."),
            orange("\"IF YOU LOVED", ORANGE + "&lME, YOU WOULD\"", "That isn't love.", RED + "&lIt's a trap."),
            orange("HIDING IT?", "If your parents", "can't know, it", "isn't safe."),
            orange("NEVER MEET UP", "Some kids went.", "Some of them", RED + "never came back."),
            orange("NO SHAME", "It's not your", "fault, even if", "you replied."),
            orange("GET OUT NOW", "Stop replying.", "Tell an adult.", RED + "&l/report them.")));

    /**
     * Two things that really happened on the server, a row each: someone who went after a 12-year-old's accounts, and
     * someone who asked a kid for their address. No names, accounts or places.
     */
    private static final Group REAL = new Group("real", "Real case signs", 0xC77DFF, "purple", "E-Dating Real Case Wall", List.of(
            purple("REAL CASE", "This happened", "on this server.", RED + "&lTo a kid."),
            purple("\"BE FRIENDS?\"", "Not one minute", "later: \"do u use", "Instagram?\""),
            purple("\"SHARE IT, IF", VIOLET + "&lUR COMFY\"", "Sounds kind.", RED + "&lIt's pressure."),
            purple("\"I AM 12\"", "The kid said so.", "The creep", RED + "&lkept going."),
            purple("10 MINUTES", "From \"hi\" to a", "creep's Insta in", RED + "&la kid's hands."),
            purple("\"WHERE DO", VIOLET + "&lU LIVE?\"", "Another creep,", RED + "&lanother kid."),
            purple("THE TRICK", "The creep gave", "an address first,", RED + "&lto get yours."),
            purple("THE KID SAID", "\"My mom says I", "can't tell you", "that.\""),
            purple("BE THAT KID", "Say no. Tell", "your parents.", RED + "&l/report them."),
            purple("BOTH BANNED", "Two creeps gone.", "There are more.", RED + "&lStay careful.")));

    /** What never to reveal, a row each: who you are, where you are, how to reach you, and what else to know. */
    private static final Group PRIVATE = new Group("private", "Privacy warning signs", 0x40C4FF, "light_blue", "Privacy Warning Wall", List.of(
            red("DON'T REVEAL", "any of this here.", "Not even to", RED + "&lonline friends."),
            blue("REAL NAME", "One search can", "lead to family,", RED + "&lthen to you."),
            blue("YOUR AGE", "It tells creeps", "who to go for.", RED + "&lDon't say it."),
            blue("YOUR BIRTHDAY", "With your name,", "it helps them", "pose as you."),
            blue("YOUR FAMILY", "Not their names,", "not their ages,", "not their jobs."),
            blue("YOUR ADDRESS", "Say it once and", "a stranger knows", RED + "&lyour door."),
            blue("YOUR SCHOOL", "Now they know", "where you are", RED + "&levery day."),
            blue("YOUR CITY", "City + name +", "school = you.", RED + "&lFound."),
            blue("HOME ALONE?", "Never say so.", "Someone may be", RED + "&lwaiting for it."),
            blue("GOING AWAY?", "Don't say when.", "Thieves look for", RED + "&lempty homes."),
            blue("PHOTOS", "Your face, room", "or window can", "give you away."),
            blue("SCREENSHOTS", "Check for names,", "emails and tabs", "before you send."),
            blue("PHONE NUMBER", "They can call,", "scam and scare", "you any time."),
            blue("DISCORD, SNAP", "One add, and they", "see your friends", "and your life."),
            blue("PASSWORDS", "No real admin", "will ever ask", "you for one."),
            blue("BANK CARDS", "Never share the", "number, not even", "a parent's."),
            blue("STRANGE LINKS", "One click can", "cost you your", "whole account."),
            red("DON'T ASK", "others for these", "things either.", RED + "&lIt's creepy."),
            green("OKAY TO SAY", "Games, builds,", "music, jokes and", "favorite colors."),
            green("ALREADY TOLD?", "Tell a parent and", "an admin today.", "It's not too late.")));

    private static final Group HELP = new Group("help", "Get help signs", 0x5CE65C, "lime", "Get Help Wall", List.of(
            green("ADMINS ARE", GREEN + "&lHERE FOR YOU", "You're not alone.", "Just ask us."),
            green("USE /REPORT", "Type /report,", "their name and", "what they did."),
            green("NOT SURE?", "Report it anyway.", "Better too many", "than too few."),
            green("CREEPY SIGN?", "Don't answer it.", "Don't break it.", RED + "&l/report them."),
            green("IN DANGER?", "Tell a parent or", "a teacher. Call", RED + "&lthe police.")));

    /**
     * The server's conduct policy in short: what gets a permanent ban, a temporary one, or a warning. Creepy behaviour is a
     * permanent one since 31 July 2026, as the book in the game says; the website's text still has it as a temporary one.
     * Fair PvP isn't in the policy, but it's a rule too. On the wall every seven signs are a row, each in one color: red for
     * a permanent ban, orange for a temporary one, yellow for a warning, and green for what helps.
     */
    private static final Group RULES = new Group("rules", "Server rules signs", 0xFFD700, "yellow", "Server Rules Wall", List.of(
            red("PERMANENT BAN", "Break red rules,", "dodge a ban, or", "never stop."),
            red("DON'T CRASH IT", "Don't try to", "crash or break", "the server."),
            red("LAG MACHINES", "Never build one.", "Redstone abuse", "counts as well."),
            red("NO CREEPS", "No creepy talk,", "no tricking kids.", RED + "&lNot even once."),
            red("NO DOXXING", "Don't leak names", "or addresses, or", "attack their PC."),
            red("NO CRIMES", "Don't break the", "law. No fake", "police calls."),
            red("NO BAD LINKS", "Nothing gross,", "cruel or illegal.", RED + "&lNot ever."),
            orange("TEMPORARY BAN", "From 3 seconds", "up to 24 hours.", "It adds up."),
            orange("NO GRIEFING", "Never change a", "build without the", "builder's OK."),
            orange("NO SPAM", "Not with commands", "either. Don't", "dodge the filter."),
            orange("NO THREATS", "Don't threaten", "to hurt others", "or yourself."),
            orange("NO ROMANCE", "No e-dating, no", "flirting. This", "is a game."),
            orange("BE YOURSELF", "Don't pretend to", "be an admin or", "another player."),
            orange("NO SETUPS", "Don't trick others", "into breaking", "a rule."),
            gold("MINOR RULES", "First a warning", "or a mute. Keep", "going: a ban."),
            gold("FAIR PVP", "No creative mode", "and no god mode", "in fights."),
            gold("NO TROLLING", "Don't annoy or", "bully players, or", "bug the admins."),
            gold("TROLL POTIONS", "Don't throw bad", "potions at other", "players."),
            gold("SOUND SPAM", "No sound", "machines that", "never stop."),
            gold("KEEP IT CLEAN", "No hateful words", "or dirty talk.", "Kids play here."),
            gold("CLEAN BUILDS", "No swastikas, no", "rude or gross", "builds.")));

    /** The last row of the rules wall. */
    private static final Group TIPS = new Group("tips", "Good to know signs", 0x5CE65C, "green", null, List.of(
            green("GET HELP", "Type /report,", "name and reason.", GREEN + "&lWe're here."),
            green("/TPTOGGLE", "Griefers around?", "Now they can't", "teleport to you."),
            green("/TPR", "Need space? It", "takes you to a", "random place."),
            green("CREEPY CHAT?", "Don't reply. Tell", "an admin and", "your parents."),
            green("STAY PRIVATE", "Never post a full", "name, address,", "phone, password."),
            green("ADS ARE OKAY", "Just don't post", "them non-stop.", "That's spam."),
            green("YOUR BOTS", "They follow the", "same rules. You", "answer for them.")));

    /** Above the signs of the rules wall: in the middle, on the left and on the right. */
    static final List<Sign> RULES_TOP = List.of(
            red("SERVER RULES", "Read them first.", "Break them and", RED + "&lyou're out."),
            sign("BREAK A RULE?", DyeColor.GRAY, "&#FFFFFF", PALE, RED + "Red: forever", ORANGE + "Orange: max 24h", YELLOW + "Yellow: warning"));

    /** House rules for an arena, which the server itself doesn't have. */
    private static final Group ARENA = new Group("arena", "PvP arena signs", 0xFF5C7A, "black", "PvP Arena Wall", List.of(
            red("PVP ARENA", "Step inside and", "you agree to", RED + "&lfight."),
            red("SURVIVAL ONLY", "Type /gms first.", "No creative, not", "even to regear."),
            red("NO GOD MODE", "Is it on? /god", "turns it off", "again."),
            red("NO FLYING", "Fight on the", "ground. /fly", "turns it off."),
            red("NO HEALING", "No /heal and no", "/feed until the", "fight is over."),
            red("FAIR GEAR", "Same gear for", "everyone. No", "one-hit swords."),
            red("WAIT FOR GO", "Nobody hits", "before the", "countdown ends."),
            red("STAY OUTSIDE", "Just watching?", "Don't shoot in", "or help anyone."),
            red("NO SPAWNKILLS", "Let them come", "back and get", "ready first."),
            red("GOOD GAME", "Win or lose, say", "gg. It's only", "a game.")));

    private static final Group WELCOME = new Group("welcome", "Welcome signs", 0xA5F28C, "white", "Welcome Wall", List.of(
            green("WELCOME!", "Build, explore", "and make friends.", GREEN + "&lHave fun!"),
            green("FIND A PLACE", "/tpr takes you", "to a random", "spot to build."),
            green("YOUR HOME", "/sethome saves", "where you are.", "/home goes back."),
            green("GET BLOCKS", "/gmc gives you", "every block.", "/gms: survival."),
            green("LOST?", "/spawn takes you", "back to where", "everyone starts."),
            green("SEE A FRIEND", "/tpa and their", "name asks if", "you can come."),
            green("NOT YOURS?", "Then don't touch", "it. Ask whoever", "built it."),
            green("BE NICE", "Real people play", "here. Many of", "them are kids."),
            green("STUCK?", "Just ask in", "chat. Someone", "will help you."),
            green("TROUBLE?", "/report, their", "name and what", "they did.")));

    private static final Group GRIEFED = new Group("griefed", "Got griefed signs", 0xD9A066, "brown", "Got Griefed Wall", List.of(
            orange("GOT GRIEFED?", "Don't panic.", "Admins can often", "bring it back."),
            orange("DON'T FIX IT", "Leave it broken,", "so we can see", "what happened."),
            orange("REMEMBER IT", "/sethome grief", "saves the place,", "so you find it."),
            orange("TELL AN ADMIN", "/report and their", "name, or ask in", "chat for help."),
            orange("NO REVENGE", "If you grief them", "back, you get", RED + "&lbanned too.")));

    private static final Group COMMANDS = new Group("commands", "Handy command signs", 0x4DD0E1, "cyan", "Handy Commands Wall", List.of(
            blue("HOMES", "/sethome name", "/home name", "/homes: see all"),
            blue("WARPS", "/warps: see all", "/warp name takes", "you there."),
            blue("VISIT PLAYERS", "/tpa name: ask", "/tpaccept: yes", "/tpdeny: no"),
            blue("NO VISITORS", "/tptoggle, and", "players can't", "teleport to you."),
            blue("WHISPER", "/msg name hello", "/r answers the", "last message."),
            blue("GAME MODES", "/gmc: creative", "/gms: survival", "/gmsp: spectator"),
            blue("FEEL BETTER", "/heal: hearts", "/feed: hunger", "Not in fights!"),
            blue("MOVE FASTER", "/fly: fly or stop", "/speed 5: fast", "/speed 1: normal"),
            blue("YOUR OWN SKY", "/ptime day", "/pweather sun", "Only you see it."),
            blue("OOPS!", "//undo reverses", "your last", "WorldEdit.")));

    private static final Group CONTEST = new Group("contest", "Build contest signs", 0xFFB3E6, "pink", "Build Contest Wall", List.of(
            gold("BUILD CONTEST", "Show us your", "best build.", YELLOW + "&lJoin in!"),
            gold("THE THEME", "Ask the host what", "to build and how", "long you have."),
            gold("YOUR SPOT", "Stay on your own.", "Don't touch what", "others build."),
            gold("YOUR OWN WORK", "No copying, no", "pasted builds", "from others."),
            gold("TIME'S UP?", "Stop building.", "Say something", "nice to others.")));

    private static final Group KEEP_OUT = new Group("keepout", "Keep out signs", 0xB39DDB, "gray", "Keep Out Wall", List.of(
            purple("PRIVATE BUILD", "Someone worked", "hard on this.", RED + "&lDon't touch."),
            purple("VISITORS", "Look around all", "you like. Just", "break nothing."),
            purple("WANT TO HELP?", "Ask the owner", "first. No answer", "means no."),
            purple("NO TNT", "No lava, no fire", "and nothing that", "goes boom."),
            purple("BROKE IT?", "Tell the owner", "and say sorry.", "It can be fixed.")));

    /** What players fool each other with in chat, and what to do about it. */
    private static final Group TRICKS = new Group("tricks", "Don't get tricked signs", 0xFFA94D, "orange", "Don't Get Tricked Wall", List.of(
            orange("IT'S A TRICK", "Some players", "fool others for", "fun. Watch out."),
            orange("\"TYPE /HACK\"", "It won't make you", "admin. It kicks", RED + "&lyou out."),
            orange("\"I'M AN ADMIN\"", "Type /list -a to", "see the real", "admins online."),
            orange("\"I'M FAMOUS\"", "Anyone can take", "a name that looks", "famous."),
            orange("\"YOU OWE ME\"", "No, you don't.", "Nobody can make", "you pay coins."),
            orange("DOUBLE COINS?", "\"Give me 100, get", "200 back.\"", RED + "&lIt's a scam."),
            orange("\"LOG IN HERE\"", "Never log in on", "a link from chat.", RED + "&lThey steal it."),
            orange("ODD COMMANDS", "Not sure what a", "command does?", "Don't type it."),
            orange("SILLY DARES", "You can always", "say no. That's", "the brave thing."),
            orange("GOT TRICKED?", "It's not your", "fault. Tell an", "admin: /report.")));

    private static final Group KIND = new Group("kind", "Kind chat signs", 0xFF9ECF, "pink", "Kind Chat Wall", List.of(
            green("KIND WORDS", "Behind every", "name is a real", "person."),
            red("NEVER SAY IT", "Never tell anyone", "to hurt", RED + "&lthemselves."),
            green("NO MEANS NO", "They said no?", "Then stop asking", "for it."),
            green("SAY IT ONCE", "People saw it.", "Don't fill the", "chat with it."),
            green("STOP COPYING", "Repeating all", "they say is only", "funny to you."),
            green("LET THEM JOIN", "Someone's alone?", "Ask them to play", "with you."),
            green("SAY SORRY", "Were you mean?", "Sorry is short,", "and it helps."),
            green("NO MESSAGES", "/msgtoggle stops", "private messages", "to you."),
            green("GOT BULLIED?", "Don't fight back.", "Tell an admin:", GREEN + "&l/report."),
            green("FEELING SAD?", "Tell a parent, a", "teacher or a", "friend. It helps.")));

    private static final Group COINS = new Group("coins", "Coins signs", 0xFFE066, "yellow", "Coins Wall", List.of(
            gold("GET COINS", "Be first to", "answer the games", "in chat."),
            gold("SPEND COINS", "/shop has fun", "things to buy.", "/wallet: yours."),
            gold("GIVE COINS", "/pay name 10", "The player name,", "not the nickname."),
            gold("COINFLIP", "It can take all", "your coins. Keep", "some for later."),
            gold("NO BEGGING", "Asking again and", "again won't make", "anyone pay.")));

    /** Signs for a shop that a player runs. */
    private static final Group SHOP = new Group("shop", "Shop and trading signs", 0xFFC04D, "brown", "Shop & Trading Wall", List.of(
            gold("COME ON IN", "Look around all", "you like. Need", "help? Just ask."),
            gold("HOW TO BUY", "Agree on a price,", "then /pay the", "seller."),
            gold("THE PRICE", "Ask first. Then a", "deal is a deal", "for both."),
            gold("PAY TO TAKE", "Nothing here is", "free, unless the", "sign says so."),
            gold("COME AGAIN", "Happy with it?", "Tell your", "friends!"),
            orange("LOOK FIRST", "Is it what they", "said? Check it", "before you pay."),
            orange("SMALL STEPS", "Don't know them?", "Trade a little", "bit at a time."),
            orange("COINS ONLY", "Never pay with", "real money or", RED + "&lyour account."),
            orange("TOO GOOD?", "If it sounds too", "good to be true,", "it's not true."),
            orange("GOT SCAMMED?", "Press F2 for a", "picture. Then", "/report them.")));

    private static final Group BUILDING = new Group("building", "Building tips signs", 0x7FD1AE, "green", "Building Tips Wall", List.of(
            green("BUILD WHERE?", "On empty land.", "Never on or in", "another build."),
            green("LEAVE ROOM", "Others want to", "make theirs", "bigger later."),
            green("ASK FIRST", "Changing someone", "else's build", "needs their OK."),
            green("BUILD AS TEAM", "Talk about it", "before you", "change things."),
            green("DECORATE", "/hdb has heads", "that look like", "food and more."),
            blue("GET THE WAND", "//wand, then left", "and right-click", "two corners."),
            blue("FILL A BOX", "//set stone fills", "all between the", "corners."),
            blue("LOOK TWICE", "Wrong corners", "can wipe out", "someone's house."),
            blue("COPY YOUR OWN", "//copy, then go", "to the new spot", "and //paste."),
            blue("WENT WRONG?", "Type //undo at", "once. Not fixed?", "Ask for help.")));

    private static final Group NAMES = new Group("names", "Name color signs", 0xD0A2FF, "purple", "Name Colors Wall", List.of(
            purple("COLOR NAMES", "/nick &cCookie", "makes your name", "&#FF5555Cookie"),
            purple("COLOR CODES", "&#FF5555Red is &c", "&#FFFF55Yellow is &e", "&#55FF55Green is &a"),
            purple("YOUR TAG", "/tag set -s Hero", "puts Hero before", "your name."),
            purple("TAKE IT OFF", "/nick off", "and /tag off", "remove them."),
            purple("NO FAKE NAMES", "Don't look like", "an admin or some", "other player."),
            purple("ALL COLORS", "To see every", "color format,", "do /einfo colors")));

    /** House rules for games, which the server itself doesn't have. */
    private static final Group SPLEEF = new Group("spleef", "Spleef signs", 0xBFEFFF, "white", "Spleef Wall", List.of(
            blue("SPLEEF", "Dig the floor", "away. Last one", "to fall wins."),
            blue("PLAY FAIR", "/gms first. No", "/fly, no /god,", "no /heal."),
            blue("ONLY DIG", "Hit the floor,", "never the other", "players."),
            blue("YOU FELL?", "Then you're out.", "Don't come back", "till next round."),
            blue("HOST DECIDES", "They say go, and", "they say who won.", "Don't argue.")));

    private static final Group HIDE = new Group("hide", "Hide and seek signs", 0x9CCC65, "lime", "Hide & Seek Wall", List.of(
            green("HIDE AND SEEK", "One seeks, the", "others hide. Stay", "in the area."),
            green("COUNT FIRST", "Seeker: count to", "30 in your head", "don't peek."),
            green("HIDE WELL", "Hold sneak, and", "walls hide your", "name."),
            green("NO CHEATING", "No /gmsp, /fly,", "disguises or", "teleports."),
            green("FOUND YOU!", "One hit and you", "help the seeker.", "Last one wins.")));

    private static final Group PARKOUR = new Group("parkour", "Parkour signs", 0xD4E157, "lime", "Parkour Wall", List.of(
            gold("PARKOUR", "Jump all the way", "to the end.", YELLOW + "&lReady? Go!"),
            gold("REAL JUMPS", "/gms first. No", "/fly, no /speed,", "no teleports."),
            gold("DON'T PUSH", "Let the one in", "front of you", "jump first."),
            gold("CHECKPOINT", "/sethome jump", "saves your spot.", "/home jump: back"),
            gold("FELL DOWN?", "Everyone does.", "Try again. You'll", "make it!")));

    private static final Group EVENT = new Group("event", "Party and event signs", 0xF06292, "magenta", "Party & Event Wall", List.of(
            purple("PARTY TIME!", "Everyone can", "come in.", VIOLET + "&lHave fun!"),
            purple("THE HOST", "Listen to them.", "They say what", "happens next."),
            purple("BRING FRIENDS", "/tpahere and", "their name asks", "them to come."),
            purple("NO FIGHTING", "No hitting, no", "TNT, no bad", "potions."),
            purple("BEFORE YOU GO", "Leave it as nice", "as it was. Thank", "the host!")));

    private static final Group CITY = new Group("city", "Roleplay city signs", 0x64B5F6, "blue", "Roleplay City Wall", List.of(
            blue("OUR CITY", "Pick a job, find", "a home and play", "along."),
            blue("GET A JOB", "Cook, builder,", "shopkeeper... Ask", "what's needed."),
            blue("GET A HOME", "Ask the mayor", "for a spot. Don't", "just take one."),
            blue("KNOCK FIRST", "It's their home.", "Go in when they", "say yes."),
            blue("THE ROADS", "Don't build on", "them or dig them", "up."),
            blue("THE POLICE", "Only catch those", "who want to play", "along."),
            blue("IT'S ONLY PLAY", "Bad guy in the", "story? Still be", "nice to people."),
            blue("NO COUPLES", "Be neighbors or", "friends. No", RED + "&ldating games."),
            blue("PLAY NAMES", "Make one up.", "Never use your", RED + "&lreal name."),
            blue("HAD ENOUGH?", "Just say so. You", "can stop playing", "any time.")));

    private static final Group REDSTONE = new Group("redstone", "Redstone without lag signs", 0xFF6B5E, "red", "Redstone Without Lag Wall", List.of(
            red("STOP THE LAG", "Lag makes the", "game slow for", "everyone."),
            red("ADD A LEVER", "So you can turn", "it off. Do that", "when you leave."),
            red("SLOW IT DOWN", "Clocks that never", "rest cause lag.", "Make them slow."),
            red("TOO MANY MOBS", "A big crowd in", "one spot is slow.", "Keep a few."),
            red("DROPPED ITEMS", "Piles cause lag", "too. Throw them", "in /trash.")));

    static final List<Group> GROUPS = List.of(RULES, TIPS, WARNINGS, TRUTH, REAL, PRIVATE, HELP, TRICKS, KIND, WELCOME, COMMANDS, NAMES, COINS, SHOP,
            BUILDING, REDSTONE, GRIEFED, KEEP_OUT, CONTEST, ARENA, SPLEEF, HIDE, PARKOUR, EVENT, CITY);

    private SafetySigns() {
    }

    private static Sign red(String title, String... rest) {
        return sign(title, DyeColor.RED, RED, PALE, rest);
    }

    private static Sign orange(String title, String... rest) {
        return sign(title, DyeColor.ORANGE, ORANGE, CREAM, rest);
    }

    private static Sign purple(String title, String... rest) {
        return sign(title, DyeColor.PURPLE, VIOLET, LILAC, rest);
    }

    private static Sign gold(String title, String... rest) {
        return sign(title, DyeColor.YELLOW, YELLOW, CREAM, rest);
    }

    private static Sign green(String title, String... rest) {
        return sign(title, DyeColor.GREEN, GREEN, MINT, rest);
    }

    private static Sign blue(String title, String... rest) {
        return sign(title, DyeColor.BLUE, YELLOW, ICE, rest);
    }

    /** The title in bold, then three lines, which can bring their own color. */
    private static Sign sign(String title, DyeColor glow, String loud, String calm, String... rest) {
        List<String> lines = new ArrayList<>();
        lines.add(loud + "&l" + title);
        for (String line : rest) lines.add(line.startsWith("&") ? line : calm + line);
        return new Sign(title, glow, List.copyOf(lines));
    }

    private static Component lore(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(style -> style.withItalic(false).withColor(color));
    }

    /** The signs above the wall this item builds, which then also gets a frame: only the rules have them. */
    public static List<ItemStack> top(ItemStack held, String builder) {
        if (!id(held).equals(RULES.id())) return List.of();
        List<Sign> signs = new ArrayList<>(RULES_TOP);
        signs.add(builtBy(builder));
        return signs.stream().map(sign -> sign.stack(RULES.color())).toList();
    }

    /** Names whoever puts the wall up. A name too wide for a sign in bold is written without it. */
    private static Sign builtBy(String builder) {
        return builtBy(builder, Minecraft.getInstance().font.width(Component.literal(builder).withStyle(ChatFormatting.BOLD)) <= 90);
    }

    /** Under the builder's name stands who designed the wall. */
    static Sign builtBy(String builder, boolean bold) {
        return sign("BUILT BY", DyeColor.BLUE, ICE, ICE, (bold ? "&#40C4FF&l" : "&#40C4FF") + builder, "Wall design:", "&#40C4FF&lxAstroBoy");
    }

    private static String id(ItemStack held) {
        CustomData data = held.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(WALL_KEY, "");
    }

    /** The signs this item puts up, in reading order. Empty if it isn't one that builds a wall. */
    public static List<ItemStack> wall(ItemStack held) {
        String id = id(held);
        for (Group group : GROUPS) {
            if (group.wallName() != null && group.id().equals(id)) return group.onWall().stream().map(sign -> sign.stack(group.color())).toList();
        }
        return List.of();
    }
}
