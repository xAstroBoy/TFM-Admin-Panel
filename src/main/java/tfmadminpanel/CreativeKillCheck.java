package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects PvP kill messages, adds a clickable [Check CK] button (/whois <killer>),
 * and parses Essentials /whois output to flag Creative/God-mode killing with
 * prefill-only punish buttons (never autosends).
 */
public final class CreativeKillCheck {
    public record KillInfo(String victim, String killer) {
    }

    private static final Pattern KILL_DIRECT = Pattern.compile(
            "^([A-Za-z0-9_]{3,16})\\s+(?:was slain|was shot|was killed|was blown up|was impaled|was fireballed|was pummeled|was doomed to fall|was squashed|was burnt to a crisp|was roasted|was stung to death)\\s+by\\s+([A-Za-z0-9_]{3,16})(?:\\s+using\\b|$)");
    private static final Pattern KILL_INDIRECT = Pattern.compile(
            "^([A-Za-z0-9_]{3,16})\\s+.+?\\s+(?:whilst fighting|whilst trying to escape|to escape|trying to escape|trying to hurt)\\s+([A-Za-z0-9_]{3,16})(?:\\s+using\\b|$)");

    // "====== WhoIs: kuro_vn_reborn ======"
    private static final Pattern WHOIS_HEADER = Pattern.compile("=+\\s*WhoIs:\\s*([A-Za-z0-9_]{3,16})\\s*=+", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHOIS_GM = Pattern.compile("^\\s*-\\s*Gamemode:\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHOIS_GOD = Pattern.compile("^\\s*-\\s*God mode:\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);

    private static final Set<String> NON_PLAYERS = Set.of(
            "arrow", "magic", "lightning", "fireball", "trident", "zombie", "skeleton",
            "creeper", "spider", "enderman", "wither", "blaze", "ghast", "slime",
            "phantom", "pillager", "vindicator", "evoker", "warden", "piglin", "hoglin",
            "witch", "guardian", "shulker", "silverfish", "drowned", "husk", "stray",
            "breeze", "bogged", "ravager", "vex", "zoglin", "dragon", "golem", "wolf",
            "bee", "llama", "llama_spit", "snowball", "egg", "anvil", "cactus", "lava"
    );

    private static final Map<String, Long> RECENT_KILLERS = new ConcurrentHashMap<>();
    private static final Map<String, Long> PENDING_CHECKS = new ConcurrentHashMap<>();

    private static String activeWhoisPlayer = null;
    private static long activeWhoisMs = 0L;
    private static String activeGm = null;
    private static String activeGod = null;
    private static boolean verdictEmitted = false;

    private CreativeKillCheck() {
    }

    public static void register() {
        // 1) Append clickable [Check CK] button to PvP kill messages
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            String clean = IntelStore.stripNoise(message.getString()).trim();
            KillInfo kill = extractKill(clean);
            if (kill == null) return message;

            RECENT_KILLERS.put(kill.killer().toLowerCase(Locale.ROOT), System.currentTimeMillis());

            String cmd = "/whois " + kill.killer();
            MutableComponent out = message.copy();
            MutableComponent btn = Component.literal(" [Check CK]").withStyle(Style.EMPTY
                    .withColor(ChatFormatting.GOLD)
                    .withBold(true)
                    .withClickEvent(new ClickEvent.RunCommand(cmd))
                    .withHoverEvent(new HoverEvent.ShowText(
                            Component.literal("Check if " + kill.killer() + " is Creative/God killing (" + cmd + ")")
                                    .withStyle(ChatFormatting.GOLD))));
            out.append(btn);
            return out;
        });

        // 2) Parse /whois output and print Creative Kill verdict if checked or recent killer
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null) return;
            String clean = IntelStore.stripNoise(message.getString()).trim();
            if (clean.isEmpty()) return;
            handleWhoisLine(clean);
        });
    }

    /** Sends /whois <player> and flags the player so the Creative/God kill verdict is printed. */
    public static void check(String player) {
        if (player == null || player.isBlank()) return;
        String clean = player.trim();
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;
        PENDING_CHECKS.put(clean.toLowerCase(Locale.ROOT), System.currentTimeMillis());
        mc.getConnection().sendCommand("whois " + clean);
    }

    /** Extracts (victim, killer) if the line is a Minecraft PvP kill message, else null. */
    public static KillInfo extractKill(String rawLine) {
        if (rawLine == null || rawLine.isBlank()) return null;
        String line = IntelStore.stripNoise(rawLine).trim();
        Matcher m = KILL_DIRECT.matcher(line);
        if (!m.find()) {
            m = KILL_INDIRECT.matcher(line);
            if (!m.find()) return null;
        }
        String victim = m.group(1);
        String killer = m.group(2);
        if (victim.equalsIgnoreCase(killer)) return null;
        if (NON_PLAYERS.contains(killer.toLowerCase(Locale.ROOT))) return null;
        return new KillInfo(victim, killer);
    }

    private static synchronized void handleWhoisLine(String clean) {
        long now = System.currentTimeMillis();

        Matcher hm = WHOIS_HEADER.matcher(clean);
        if (hm.find()) {
            activeWhoisPlayer = hm.group(1);
            activeWhoisMs = now;
            activeGm = null;
            activeGod = null;
            verdictEmitted = false;
            return;
        }

        if (activeWhoisPlayer == null || (now - activeWhoisMs) > 4000L || verdictEmitted) {
            return;
        }

        Matcher gm = WHOIS_GM.matcher(clean);
        if (gm.find()) {
            activeGm = gm.group(1).toLowerCase(Locale.ROOT);
            maybeEmitVerdict(now);
            return;
        }

        Matcher god = WHOIS_GOD.matcher(clean);
        if (god.find()) {
            activeGod = god.group(1).toLowerCase(Locale.ROOT);
            maybeEmitVerdict(now);
        }
    }

    private static void maybeEmitVerdict(long now) {
        if (activeGm == null || activeGod == null || verdictEmitted) return;

        String key = activeWhoisPlayer.toLowerCase(Locale.ROOT);
        Long pending = PENDING_CHECKS.remove(key);
        Long recentKill = RECENT_KILLERS.get(key);
        boolean wasRequested = pending != null && (now - pending) < 10_000L;
        boolean wasRecentKiller = recentKill != null && (now - recentKill) < 120_000L;
        if (!wasRequested && !wasRecentKiller) return;

        verdictEmitted = true;
        String player = activeWhoisPlayer;
        boolean creative = "creative".equals(activeGm) || "spectator".equals(activeGm);
        boolean godOn = "true".equals(activeGod);
        boolean violation = creative || godOn;

        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            MutableComponent msg = Component.literal("[TFM] ").withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD);
            if (violation) {
                String tag = creative && godOn ? "CREATIVE + GOD KILL"
                        : creative ? "CREATIVE KILL" : "GOD MODE KILL";
                msg.append(Component.literal("⚠ " + tag + ": ").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
                msg.append(Component.literal(player).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
                msg.append(Component.literal(" (GM: " + activeGm + ", God: " + activeGod + ")").withStyle(ChatFormatting.GRAY));
                msg.append(fillButton(" [Fill /smite]", "/smite " + player + " ", ChatFormatting.YELLOW));
                msg.append(fillButton(" [Fill /noob]", "/noob " + player + " ", ChatFormatting.GOLD));
                msg.append(fillButton(" [Fill /noob -rb]", "/noob -rb " + player + " ", ChatFormatting.RED));
            } else {
                msg.append(Component.literal("✓ CLEAN PvP: ").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
                msg.append(Component.literal(player).withStyle(ChatFormatting.WHITE));
                msg.append(Component.literal(" (GM: " + activeGm + ", God: " + activeGod + ")").withStyle(ChatFormatting.GRAY));
            }
            mc.player.sendSystemMessage(msg);
        });
    }

    private static MutableComponent fillButton(String label, String cmd, ChatFormatting color) {
        return Component.literal(label).withStyle(Style.EMPTY
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.literal("Prefill chat (never autosends): " + cmd + "<reason>").withStyle(color))));
    }
}
