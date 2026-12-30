package tfmadminpanel;

import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Appends a clickable [TP] button to any server message containing coordinates, such as:
 *   [EntitySizeGuard] ... CAT@flatlands:-73706,64,-455963
 *   ----- CoreProtect ----- (x-207436/y79/z800468)
 */
public final class ChatCoordTp {
    private static final String COMMAS = "(?<x>-?\\d{1,8})\\s*,\\s*(?<y>-?\\d{1,4})\\s*,\\s*(?<z>-?\\d{1,8})";
    /** Ways the server writes a place, the ones with a world first. */
    private static final List<Pattern> PLACES = List.of(
            // "[ItemValidator] ... @ flatlands: (102214, 64, 537460)"
            Pattern.compile("@\\s*(?<w>[A-Za-z0-9_-]{1,64}):\\s*\\(?" + COMMAS + "(?![\\d.])"),
            // "flatlands:-73706,64,-455963"
            Pattern.compile("\\b(?!(?:at|pos|position|coords?|loc|location):)(?<w>[A-Za-z0-9_-]{2,32}):" + COMMAS + "(?![\\d.])", Pattern.CASE_INSENSITIVE),
            // "Name has thrown 3 potions (at 102214, 64, 537460 in flatlands)" of /potionspy
            Pattern.compile("\\(at " + COMMAS + " in (?<w>[A-Za-z0-9_-]{1,64})\\)"),
            // "[Zombie] at flatlands (102214, 64, 537460) filtered: ..." of the text filter
            Pattern.compile("\\bat (?<w>[A-Za-z0-9_-]{1,64}) \\(" + COMMAS + "\\)"),
            // "- Location: flatlands, 102214, 64, 537460" in Sundries' /whois
            Pattern.compile("^\\s*- Location: (?<w>[A-Za-z0-9_-]{1,64}), " + COMMAS + "$"),
            // "x-207436/y79/z800468", also with "/world" after it, or "X: 100 Y: 64 Z: -200"
            Pattern.compile("x\\s*[:=]?\\s*(?<x>-?\\d{1,8})[/,\\s]+y\\s*[:=]?\\s*(?<y>-?\\d{1,4})[/,\\s]+z\\s*[:=]?\\s*(?<z>-?\\d{1,8})(?![\\d.])(?:/(?<w>[A-Za-z0-9_-]{1,64}))?",
                    Pattern.CASE_INSENSITIVE),
            // "(-73706, 64, -455963)" or "-73706,64,-455963"
            Pattern.compile("(?:^|[\\s(\\[])" + COMMAS + "(?:$|[\\s)\\]])"));

    /** "- flatlands 104368, 535312: 5 entities", a chunk in what /tps prints for admins. */
    private static final Pattern CHUNK = Pattern.compile("^\\s*- ([A-Za-z0-9_-]{1,64}) (-?\\d{1,8}), (-?\\d{1,8}): \\d+ entit(?:y|ies)\\b");

    /**
     * A place written in chat.
     *
     * @param world  the world's name, or empty if the line doesn't say
     * @param coords "x y z", or "x z" for a chunk: CoreProtect then keeps your height, or goes up to where it's free
     */
    record Place(String world, String coords) {
        /** Sundries' /tp only takes players and its /tppos only this world, so CoreProtect goes to the others. */
        String command() {
            return world.isEmpty() ? "/tppos " + coords : "/co teleport " + world + " " + coords;
        }
    }

    // e.g. "yamato_1tk has thrown 9 potions (click to teleport)"
    private static final Pattern POTION_THROW = Pattern.compile(
            "^(?:\\[[^\\]]+\\]\\s+)?([A-Za-z0-9_]{3,16})\\s+has thrown\\s+\\d+\\s+potions?\\b",
            Pattern.CASE_INSENSITIVE);
    // e.g. "[ItemValidator] Blocked 1 cursed item(s). ... by Xx_Master_sub_xX"
    private static final Pattern ITEM_VALIDATOR = Pattern.compile(
            "^\\[ItemValidator\\].*?\\bby\\s+([A-Za-z0-9_]{3,16})\\b",
            Pattern.CASE_INSENSITIVE);

    // e.g. "Pentaax1: /ignore xAstroBoy1"
    private static final Pattern IGNORE_CMD = Pattern.compile(
            "^(?:\\[[^\\]]+\\]\\s+)?([A-Za-z0-9_]{3,16}):\\s*/ignore\\s+([A-Za-z0-9_]{3,16})\\b",
            Pattern.CASE_INSENSITIVE);

    private ChatCoordTp() {
    }

    public static void register() {
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            Component out = appendTpIfCoords(message);
            out = appendInvSeeIfAlert(out);
            return appendIgnoreCounter(out);
        });
    }

    private static Component appendIgnoreCounter(Component message) {
        String raw = IntelStore.stripNoise(message.getString()).trim();
        if (raw.isEmpty() || !raw.contains("/ignore")) return message;
        Matcher m = IGNORE_CMD.matcher(raw);
        if (!m.find()) return message;

        String player = m.group(1);
        String target = m.group(2);
        MutableComponent out = message.copy();
        out.append(suggestBtn(" [Fill /warn]", "/warn " + player + " ", ChatFormatting.GOLD,
                "Prefill /warn, which also shows on their screen (bypasses /ignore & hidden chat)"));
        out.append(suggestBtn(" [Fill /say]", "/say " + player + " ", ChatFormatting.AQUA,
                "Prefill /say (bypasses /ignore)"));
        out.append(suggestBtn(" [Fill /gcmd unignore]", "/gcmd " + player + " ignore " + target, ChatFormatting.LIGHT_PURPLE,
                "Prefill /gcmd to force-unignore " + target));
        return out;
    }

    private static MutableComponent suggestBtn(String label, String cmd, ChatFormatting color, String hover) {
        return Component.literal(label).withStyle(Style.EMPTY
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover + ": " + cmd).withStyle(color))));
    }

    private static Component appendInvSeeIfAlert(Component message) {
        String raw = IntelStore.stripNoise(message.getString()).trim();
        if (raw.isEmpty()) return message;

        String player = null;
        Matcher pm = POTION_THROW.matcher(raw);
        if (pm.find()) {
            player = pm.group(1);
        } else {
            Matcher im = ITEM_VALIDATOR.matcher(raw);
            if (im.find()) {
                player = im.group(1);
            }
        }
        if (player == null) return message;

        String cmd = "/openinv " + player;
        MutableComponent out = message.copy();
        out.append(Component.literal(" [InvSee]").withStyle(Style.EMPTY
                .withColor(ChatFormatting.GOLD)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.literal("Open " + player + "'s inventory (" + cmd + ")").withStyle(ChatFormatting.GOLD)))));
        return out;
    }

    private static Component appendTpIfCoords(Component message) {
        String raw = IntelStore.stripNoise(message.getString());
        if (raw.isEmpty() || !hasDigit(raw)) return message;
        // Never treat BookSpy page lists like "(pages 1, 2, 3, 4, 5)" as coordinates
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("edited book") || lower.contains("signed book") || lower.contains("edited sign")) {
            return message;
        }

        Place place = place(raw);
        if (place == null) return message;

        String hoverText = "Click to teleport: " + place.command() + (place.world().isEmpty() ? "\nIn the world you're in" : "\nFrom any world");
        return message.copy().append(Component.literal(" [TP]").withStyle(Style.EMPTY
                .withColor(ChatFormatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(place.command()))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hoverText).withStyle(ChatFormatting.GREEN)))));
    }

    /** The first place in a line without formatting codes, or null. */
    static @Nullable Place place(String line) {
        Matcher chunk = CHUNK.matcher(line);
        // Its corner is what's printed, so 8 further is the middle.
        if (chunk.find()) return new Place(chunk.group(1), (Integer.parseInt(chunk.group(2)) + 8) + " " + (Integer.parseInt(chunk.group(3)) + 8));
        for (Pattern pattern : PLACES) {
            Matcher m = pattern.matcher(line);
            if (!m.find()) continue;
            String world = m.namedGroups().containsKey("w") ? m.group("w") : null;
            return new Place(world == null ? "" : world, m.group("x") + " " + m.group("y") + " " + m.group("z"));
        }
        return null;
    }

    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') return true;
        }
        return false;
    }
}
