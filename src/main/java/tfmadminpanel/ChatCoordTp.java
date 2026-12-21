package tfmadminpanel;

import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Appends a clickable [TP] button to any server message containing coordinates, such as:
 *   [EntitySizeGuard] ... CAT@flatlands:-73706,64,-455963
 *   ----- CoreProtect ----- (x-207436/y79/z800468)
 */
public final class ChatCoordTp {
    // e.g. "flatlands:-73706,64,-455963" or "CAT@flatlands:-73706,64,-455963"
    private static final Pattern WORLD_COORDS = Pattern.compile(
            "(?:@|\\b)([A-Za-z0-9_-]{2,32}):(-?\\d{1,7})\\s*,\\s*(-?\\d{1,4})\\s*,\\s*(-?\\d{1,7})(?![\\d.])");
    // e.g. "x-207436/y79/z800468" or "X: 100 Y: 64 Z: -200"
    private static final Pattern XYZ_COORDS = Pattern.compile(
            "x\\s*[:=]?\\s*(-?\\d{1,7})[/,\\s]+y\\s*[:=]?\\s*(-?\\d{1,4})[/,\\s]+z\\s*[:=]?\\s*(-?\\d{1,7})(?![\\d.])",
            Pattern.CASE_INSENSITIVE);
    // e.g. "(-73706, 64, -455963)" or "-73706,64,-455963"
    private static final Pattern PLAIN_COORDS = Pattern.compile(
            "(?:^|[\\s(\\[])(-?\\d{1,7})\\s*,\\s*(-?\\d{1,4})\\s*,\\s*(-?\\d{1,7})(?:$|[\\s)\\]])");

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
                "Prefill /warn (bypasses /ignore)"));
        out.append(suggestBtn(" [Fill /title]", "/minecraft:title " + player + " title {\"text\":\"\",\"color\":\"red\"}", ChatFormatting.RED,
                "Prefill on-screen /minecraft:title (bypasses /ignore & hidden chat)"));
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

        String world = null;
        String x = null, y = null, z = null;

        Matcher m = WORLD_COORDS.matcher(raw);
        if (m.find()) {
            world = m.group(1);
            x = m.group(2);
            y = m.group(3);
            z = m.group(4);
        } else {
            m = XYZ_COORDS.matcher(raw);
            if (m.find()) {
                x = m.group(1);
                y = m.group(2);
                z = m.group(3);
            } else {
                m = PLAIN_COORDS.matcher(raw);
                if (m.find()) {
                    x = m.group(1);
                    y = m.group(2);
                    z = m.group(3);
                }
            }
        }

        if (x == null) return message;

        String tpCmd = "/tp " + x + " " + y + " " + z;
        String hoverText = "Click to teleport: " + tpCmd + (world != null ? (" (world: " + world + ")") : "");

        MutableComponent out = message.copy();
        MutableComponent tpBtn = Component.literal(" [TP]").withStyle(Style.EMPTY
                .withColor(ChatFormatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(tpCmd))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hoverText).withStyle(ChatFormatting.GREEN))));
        out.append(tpBtn);

        if (world != null) {
            String tpposCmd = "/tppos " + x + " " + y + " " + z + " " + world;
            MutableComponent worldBtn = Component.literal(" [TP:" + world + "]").withStyle(Style.EMPTY
                    .withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent.SuggestCommand(tpposCmd))
                    .withHoverEvent(new HoverEvent.ShowText(
                            Component.literal("Cross-world: " + tpposCmd).withStyle(ChatFormatting.AQUA))));
            out.append(worldBtn);
        }

        return out;
    }

    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') return true;
        }
        return false;
    }
}
