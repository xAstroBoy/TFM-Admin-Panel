package tfmadminpanel.toolkit;

import net.minecraft.ChatFormatting;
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
 * Written signs with the server's rules and against e-dating and giving away personal details, one by one or as a whole wall.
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
            List<Component> messages = new ArrayList<>();
            for (String line : lines) messages.add(Toolkit.text(line));
            SignText text = new SignText(List.copyOf(messages), List.copyOf(messages), glow, true);
            stack.set(DataComponents.SIGN_TEXT_FRONT, text);
            stack.set(DataComponents.SIGN_TEXT_BACK, text);
            stack.set(DataComponents.WAXED, Unit.INSTANCE);
            return stack;
        }
    }

    /** The item that builds all signs of a group at once: a hanging sign, in the wood closest to the color of the group. */
    record Wall(String id, String name, int color, int signs) implements TfToolkit.Entry {
        @Override
        public ItemStack stack(int section) {
            String wood = switch (id) {
                case "rules" -> "bamboo";
                case "warnings" -> "mangrove";
                case "truth" -> "acacia";
                case "real" -> "crimson";
                case "private" -> "warped";
                // No wood is green, so this one is pink.
                case "help" -> "cherry";
                default -> "dark_oak";
            };
            ItemStack stack = new ItemStack(TfToolkit.item(wood + "_hanging_sign", Items.DARK_OAK_HANGING_SIGN));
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

    /** The items that build the walls. */
    static TfToolkit.Section walls() {
        List<TfToolkit.Entry> walls = new ArrayList<>();
        for (Group group : GROUPS) {
            if (group.wallName() != null) walls.add(new Wall(group.id(), group.wallName(), group.color(), group.onWall().size()));
        }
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

    private static final Group PRIVATE =new Group("private", "Private info signs", 0x40C4FF, "light_blue", "Private Info Wall", List.of(
            blue("NEVER SHARE", YELLOW + "&lTHESE ONLINE", "Not with friends", "from a server."),
            blue("REAL NAME", "One search can", "lead to family,", RED + "&lthen to you."),
            blue("YOUR AGE", "It tells creeps", "who to go for.", RED + "&lDon't say it."),
            blue("YOUR ADDRESS", "Say it once and", "a stranger knows", RED + "&lyour door."),
            blue("YOUR SCHOOL", "Now they know", "where you are", RED + "&levery day."),
            blue("YOUR CITY", "City + name +", "school = you.", RED + "&lFound."),
            blue("HOME ALONE?", "Never say so.", "Someone may be", RED + "&lwaiting for it."),
            blue("PHOTOS", "Your face, room", "or window can", "give you away."),
            blue("SCREENSHOTS", "Check for names,", "emails and tabs", "before you send."),
            blue("PHONE NUMBER", "They can call,", "scam and scare", "you any time."),
            blue("DISCORD, SNAP", "One add, and they", "see your friends", "and your life."),
            blue("PASSWORDS", "No real admin", "will ever ask", "you for one."),
            blue("STRANGE LINKS", "One click can", "cost you your", "whole account."),
            blue("YOUR BIRTHDAY", "With your name,", "it helps them", "pose as you."),
            blue("ALREADY TOLD?", "Tell a parent and", "an admin today.", "It's not too late.")));

    private static final Group HELP = new Group("help", "Get help signs", 0x5CE65C, "lime", "Get Help Wall", List.of(
            green("ADMINS ARE", GREEN + "&lHERE FOR YOU", "You're not alone.", "Just ask us."),
            green("USE /REPORT", "Type /report,", "their name and", "what they did."),
            green("NOT SURE?", "Report it anyway.", "Better too many", "than too few."),
            green("CREEPY SIGN?", "Don't answer it.", "Don't break it.", RED + "&l/report them."),
            green("IN DANGER?", "Tell a parent or", "a teacher. Call", RED + "&lthe police.")));

    /**
     * The server's conduct policy of 1 August 2026 in short: what gets a permanent ban, a temporary one, or a warning.
     * Fair PvP isn't in the policy, but it's a rule too. On the wall every seven signs are a row, each in one color: red for
     * a permanent ban, orange for a temporary one, yellow for a warning, and green for what helps.
     */
    private static final Group RULES = new Group("rules", "Server rules signs", 0xFFD700, "yellow", "Server Rules Wall", List.of(
            red("PERMANENT BAN", "Break red rules,", "or any rule too", "often: forever."),
            red("DON'T CRASH IT", "Don't try to", "crash or break", "the server."),
            red("LAG MACHINES", "Never build one.", "Redstone abuse", "counts as well."),
            red("NO DOXXING", "Never leak where", "someone lives or", "who they are."),
            red("NO ATTACKS", "Don't attack", "anyone's PC or", "internet."),
            red("NO CRIMES", "Don't break the", "law. No fake", "police calls."),
            red("NO BAD LINKS", "Nothing gross,", "cruel or illegal.", RED + "&lNot ever."),
            orange("TEMPORARY BAN", "From 3 seconds", "up to 24 hours.", "It adds up."),
            orange("NO GRIEFING", "Never change a", "build without the", "builder's OK."),
            orange("NO SPAM", "Not with commands", "either. Don't", "dodge the filter."),
            orange("NO THREATS", "Don't threaten", "to hurt others", "or yourself."),
            orange("NO ROMANCE", "No e-dating, no", "flirting. This", "is a game."),
            orange("BE YOURSELF", "Don't pretend to", "be an admin or", "another player."),
            orange("NO CREEPS", "No creepy talk,", "no bullying, no", "tricking kids."),
            gold("MINOR RULES", "First a warning", "or a mute. Keep", "going: a ban."),
            gold("FAIR PVP", "No creative mode", "and no god mode", "in fights."),
            gold("NO TROLLING", "Don't annoy or", "trick players, or", "bug the admins."),
            gold("TROLL POTIONS", "Don't throw bad", "potions at other", "players."),
            gold("SOUND SPAM", "No sound", "machines that", "never stop."),
            gold("KEEP IT CLEAN", "No hateful words", "or dirty talk.", "Kids play here."),
            gold("CLEAN BUILDS", "No swastikas, no", "rude or gross", "builds.")));

    /** The last row of the rules wall. */
    private static final Group TIPS = new Group("tips", "Good to know signs", 0x5CE65C, "green", null, List.of(
            green("REPORT THEM", "Type /report,", "name and reason.", GREEN + "&lWe're here."),
            green("STAY PRIVATE", "Never post a full", "name, address,", "phone, password."),
            green("ADS ARE OKAY", "Just don't post", "them non-stop.", "That's spam."),
            green("YOUR BOTS", "They follow the", "same rules. You", "answer for them."),
            green("CREEPY CHAT?", "Don't reply. Tell", "an admin and", "your parents."),
            green("NEED SPACE?", "Type /tpr to go", "to a random", "place and build."),
            green("GRIEFERS?", "Type /tptoggle", "so players can't", "teleport to you.")));

    /** Above the signs of the rules wall: in the middle, on the left and on the right. */
    static final List<Sign> RULES_TOP = List.of(
            red("SERVER RULES", "Read them first.", "Break them and", RED + "&lyou're out."),
            sign("BREAK A RULE?", DyeColor.GRAY, "&#FFFFFF", PALE, RED + "Red: forever", ORANGE + "Orange: max 24h", YELLOW + "Yellow: warning"),
            sign("WALL MADE BY", DyeColor.BLUE, ICE, ICE, "&#40C4FF&lxAstroBoy", "Thanks for", "reading it!"));

    static final List<Group> GROUPS = List.of(RULES, TIPS, WARNINGS, TRUTH, REAL, PRIVATE, HELP);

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
    public static List<ItemStack> top(ItemStack held) {
        return id(held).equals(RULES.id()) ? RULES_TOP.stream().map(sign -> sign.stack(RULES.color())).toList() : List.of();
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
