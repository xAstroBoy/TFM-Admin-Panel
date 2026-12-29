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

    /** The killer added by {@link DeathMessages}, who may have a prefix. */
    private static final Pattern KILL_ADDED = Pattern.compile(
            "^([A-Za-z0-9_]{3,16})\\s.*, killed by (?:\\[[^\\]]*\\]\\s*)*([A-Za-z0-9_]{3,16})(?:\\s+using\\b|$)");

    // "====== WhoIs: kuro_vn_reborn ======"
    private static final Pattern WHOIS_HEADER = Pattern.compile("=+\\s*WhoIs:\\s*([A-Za-z0-9_]{3,16})\\s*=+", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHOIS_GM = Pattern.compile("^\\s*-\\s*Gamemode:\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHOIS_GOD = Pattern.compile("^\\s*-\\s*God mode:\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHOIS_FLY = Pattern.compile("^\\s*-\\s*Fly mode:\\s*([A-Za-z]+)", Pattern.CASE_INSENSITIVE);

    private static final Set<String> NON_PLAYERS = Set.of(
            "arrow", "magic", "lightning", "fireball", "trident", "zombie", "skeleton",
            "creeper", "spider", "enderman", "wither", "blaze", "ghast", "slime",
            "phantom", "pillager", "vindicator", "evoker", "warden", "piglin", "hoglin",
            "witch", "guardian", "shulker", "silverfish", "drowned", "husk", "stray", "frostbite",
            "breeze", "bogged", "ravager", "vex", "zoglin", "dragon", "golem", "wolf",
            "bee", "llama", "llama_spit", "snowball", "egg", "anvil", "cactus", "lava"
    );

    private static final Map<String, Long> RECENT_KILLERS = new ConcurrentHashMap<>();
    private static final Map<String, Long> PENDING_CHECKS = new ConcurrentHashMap<>();

    private static String activeWhoisPlayer = null;
    private static long activeWhoisMs = 0L;
    private static String activeGm = null;
    private static String activeGod = null;
    private static String activeFly = null;
    private static boolean swallowWhois = false;
    private static boolean verdictEmitted = false;

    private CreativeKillCheck() {
    }

    public static void register() {
        // 1) Append clickable [Check CK] button to PvP kill messages
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            KillInfo kill = DeathMessages.kill(message);
            message = DeathMessages.complete(message);
            if (kill == null) kill = extractKill(message, message.getString());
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

        // 2) Intercept & swallow floody /whois lines during a CK check, keeping only our crisp 1-line verdict
        LoaderPlatform.onAllowGameMessage((message, overlay) -> {
            if (overlay || message == null) return true;
            String clean = IntelStore.stripNoise(message.getString()).trim();
            if (clean.isEmpty()) return true;
            return !handleWhoisLine(clean);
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
            if (!m.find()) {
                m = KILL_ADDED.matcher(line);
                if (!m.find()) return null;
            }
        }
        String victim = m.group(1);
        String killer = m.group(2);
        if (victim.equalsIgnoreCase(killer)) return null;
        if (NON_PLAYERS.contains(killer.toLowerCase(Locale.ROOT))) return null;
        return new KillInfo(victim, killer);
    }

    /** As {@link #extractKill(String)}, but not when the message shows that the killer or the victim is a mob with a name. */
    public static KillInfo extractKill(Component message, String rawLine) {
        KillInfo kill = extractKill(rawLine);
        if (kill == null || message == null) return kill;
        return DeathMessages.isMob(message, kill.killer()) || DeathMessages.isMob(message, kill.victim()) ? null : kill;
    }

    /** Returns true if this /whois line should be swallowed (suppressed from chat flood). */
    private static synchronized boolean handleWhoisLine(String clean) {
        long now = System.currentTimeMillis();

        Matcher hm = WHOIS_HEADER.matcher(clean);
        if (hm.find()) {
            String player = hm.group(1);
            String key = player.toLowerCase(Locale.ROOT);
            Long pending = PENDING_CHECKS.get(key);
            Long recentKill = RECENT_KILLERS.get(key);
            boolean wasRequested = pending != null && (now - pending) < 10_000L;
            boolean wasRecentKiller = recentKill != null && (now - recentKill) < 120_000L;

            activeWhoisPlayer = player;
            activeWhoisMs = now;
            activeGm = null;
            activeGod = null;
            activeFly = null;
            verdictEmitted = false;
            swallowWhois = wasRequested || wasRecentKiller;
            return swallowWhois;
        }

        if (activeWhoisPlayer == null || (now - activeWhoisMs) > 2000L) {
            swallowWhois = false;
            return false;
        }

        // Essentials /whois detail lines all start with "- "
        boolean isDetailLine = clean.startsWith("-") || clean.startsWith("•");
        if (!isDetailLine) {
            return false;
        }

        Matcher gm = WHOIS_GM.matcher(clean);
        if (gm.find()) {
            activeGm = gm.group(1).toLowerCase(Locale.ROOT);
            maybeEmitVerdict(now);
            return swallowWhois;
        }

        Matcher god = WHOIS_GOD.matcher(clean);
        if (god.find()) {
            activeGod = god.group(1).toLowerCase(Locale.ROOT);
            maybeEmitVerdict(now);
            return swallowWhois;
        }

        Matcher fly = WHOIS_FLY.matcher(clean);
        if (fly.find()) {
            activeFly = fly.group(1).toLowerCase(Locale.ROOT);
            maybeEmitVerdict(now);
            return swallowWhois;
        }

        return swallowWhois;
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
        String gmVal = activeGm;
        String godVal = activeGod;
        String flyVal = activeFly;
        boolean creative = "creative".equals(gmVal) || "spectator".equals(gmVal);
        boolean godOn = "true".equals(godVal);
        boolean violation = creative || godOn;
        String details = " (GM: " + gmVal + ", God: " + godVal + (flyVal != null ? ", Fly: " + flyVal : "") + ")";

        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            MutableComponent msg = Component.literal("[TFM] ").withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD);
            if (violation) {
                String tag = creative && godOn ? "CREATIVE + GOD KILL"
                        : creative ? "CREATIVE KILL" : "GOD MODE KILL";
                msg.append(Component.literal("⚠ " + tag + ": ").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
                msg.append(Component.literal(player).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
                msg.append(Component.literal(details).withStyle(ChatFormatting.GRAY));
                int smites = PunishmentLog.smites(player);
                msg.append(fillButton(smites == 0 ? " [Fill /smite]" : " [Fill /smite, had " + smites + "/" + PunishmentLog.LIMIT + "]", "/smite " + player + " ", ChatFormatting.YELLOW));
                msg.append(fillButton(" [Fill /noob]", "/noob " + player + " ", ChatFormatting.GOLD));
                msg.append(fillButton(" [Fill /noob -rb]", "/noob -rb " + player + " ", ChatFormatting.RED));
            } else {
                msg.append(Component.literal("✓ CLEAN PvP: ").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
                msg.append(Component.literal(player).withStyle(ChatFormatting.WHITE));
                msg.append(Component.literal(details).withStyle(ChatFormatting.GRAY));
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
