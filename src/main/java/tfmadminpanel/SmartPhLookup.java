package tfmadminpanel;

import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Automated multi-IP lookup pipeline for TotalFreedom:
 * - Smart PH:   /ph <user> 1   + resolve ALL IPs via /ips (online) or /seen (offline) -> /ph <ip> 1 for each IP
 * - Smart Alts: /alts player <user> + resolve ALL IPs via /ips (online) or /seen (offline) -> /alts ip <ip> for each IP
 * - Smart Seen: resolve ALL IPs via /ips (online) or /seen (offline) -> /seen <ip> for each IP
 */
public final class SmartPhLookup {
    public enum Mode {
        PH("Smart PH"),
        ALTS("Smart Alts"),
        SEEN_IP("Smart /seen IP");

        final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    private static final int MAX_IPS_PER_RUN = 8;
    private static final Pattern IPV4 = Pattern.compile("(?<![\\d.])((?:\\d{1,3}\\.){3}\\d{1,3})(?![\\d.])");
    private static final Pattern IPS_LINE = Pattern.compile("^([A-Za-z0-9_]{3,16})'s IP\\(s\\):\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEEN_HEADER = Pattern.compile("^Player\\s+[^A-Za-z0-9_]*([A-Za-z0-9_]{3,16})\\s+(?:is|has been)\\s+(?:online|offline)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEEN_IP = Pattern.compile("^-?\\s*IP Address:\\s*/?((?:\\d{1,3}\\.){3}\\d{1,3})\\b", Pattern.CASE_INSENSITIVE);

    private static Mode activeMode = Mode.PH;
    private static String pendingPlayer = "";
    private static boolean waitingForIp = false;
    private static boolean triedSeenFallback = false;
    private static boolean sawSeenHeader = false;
    private static long expiresAt = 0L;

    private static final Deque<String> QUEUED_CMDS = new ArrayDeque<>();
    private static long nextCmdAt = 0L;

    private SmartPhLookup() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null || !waitingForIp) return;
            onGameMessage(IntelStore.stripNoise(message.getString()).trim());
        });

        LoaderPlatform.onClientTick(mc -> {
            long now = System.currentTimeMillis();
            if (waitingForIp && now > expiresAt) {
                waitingForIp = false;
                pendingPlayer = "";
                sawSeenHeader = false;
            }
            if (!QUEUED_CMDS.isEmpty() && now >= nextCmdAt) {
                if (mc.getConnection() != null) {
                    String cmd = QUEUED_CMDS.pollFirst();
                    if (cmd != null && !cmd.isBlank()) {
                        mc.getConnection().sendCommand(cmd);
                        nextCmdAt = now + 450L;
                    }
                } else {
                    QUEUED_CMDS.clear();
                }
            }
        });
    }

    public static void run(String target) {
        run(target, Mode.PH);
    }

    public static void runAlts(String target) {
        run(target, Mode.ALTS);
    }

    public static void runSeenIp(String target) {
        run(target, Mode.SEEN_IP);
    }

    public static void run(String target, Mode mode) {
        if (target == null || target.isBlank()) return;
        String clean = IntelStore.cleanTarget(target);
        if (clean == null || clean.isBlank()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;

        AdminPresets.targetPlayer = clean;
        QUEUED_CMDS.clear();
        nextCmdAt = 0L;
        activeMode = mode;

        // If target is already an IP, run directly on it (and on associated player for PH/ALTS if known)
        if (IntelStore.isValidIpOrWildcard(clean)) {
            waitingForIp = false;
            queue(cmdForIp(mode, clean));
            String owner = IntelStore.playerForIp(clean);
            if (!owner.isBlank() && mode != Mode.SEEN_IP) {
                queue(cmdForUser(mode, owner));
                toast(mc, mode.label + ": checking " + clean + " & " + owner);
            } else {
                toast(mc, mode.label + ": checking IP " + clean);
            }
            return;
        }

        // Username target: run user-level command immediately (for PH / ALTS)
        if (mode == Mode.PH || mode == Mode.ALTS) {
            queue(cmdForUser(mode, clean));
        }

        // If online, ALWAYS query /ips so we capture ALL IPs (not just 1 cached IP).
        // If offline, use cached IPs if we already have them, or query /seen.
        boolean online = isOnline(mc, clean);
        List<String> cachedIps = IntelStore.ipsFor(clean);
        if (!online && !cachedIps.isEmpty()) {
            pendingPlayer = clean;
            waitingForIp = false;
            finishWithIps(mc, new LinkedHashSet<>(cachedIps));
            return;
        }

        pendingPlayer = clean;
        waitingForIp = true;
        sawSeenHeader = false;
        expiresAt = System.currentTimeMillis() + 6000L;

        if (online) {
            triedSeenFallback = false;
            queue("ips " + clean);
            toast(mc, mode.label + ": " + clean + " (online -> fetching /ips)...");
        } else {
            triedSeenFallback = true;
            queue("seen " + clean);
            toast(mc, mode.label + ": " + clean + " (offline -> fetching /seen)...");
        }
    }

    private static String cmdForUser(Mode mode, String user) {
        return switch (mode) {
            case PH -> "ph " + user + " 1";
            case ALTS -> "alts player " + user;
            case SEEN_IP -> "seen " + user;
        };
    }

    private static String cmdForIp(Mode mode, String ip) {
        return switch (mode) {
            case PH -> "ph " + ip + " 1";
            case ALTS -> "alts ip " + ip;
            case SEEN_IP -> "seen " + ip;
        };
    }

    private static void onGameMessage(String line) {
        if (line.isEmpty() || pendingPlayer.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();

        // 1) /ips output: "<Player>'s IP(s): 1.2.3.4, 5.6.7.8"
        Matcher mIps = IPS_LINE.matcher(line);
        if (mIps.find() && mIps.group(1).equalsIgnoreCase(pendingPlayer)) {
            Set<String> ips = extractAllIps(mIps.group(2));
            if (!ips.isEmpty()) {
                finishWithIps(mc, ips);
                return;
            }
        }

        // 2) /seen header + IP line
        Matcher mSeen = SEEN_HEADER.matcher(line);
        if (mSeen.find() && mSeen.group(1).equalsIgnoreCase(pendingPlayer)) {
            sawSeenHeader = true;
            return;
        }

        if (sawSeenHeader) {
            Matcher mSeenIp = SEEN_IP.matcher(line);
            if (mSeenIp.find()) {
                String ip = mSeenIp.group(1);
                if (IntelStore.isValidIpOrWildcard(ip)) {
                    Set<String> ips = new LinkedHashSet<>();
                    ips.add(ip);
                    finishWithIps(mc, ips);
                    return;
                }
            }
        }

        // 3) Fallback: if /ips said player not found / offline, try /seen automatically
        String low = line.toLowerCase(Locale.ROOT);
        if (!triedSeenFallback && (low.contains("player not found") || low.contains("not online") || low.contains("no ip"))) {
            triedSeenFallback = true;
            queue("seen " + pendingPlayer);
        }
    }

    private static void finishWithIps(Minecraft mc, Set<String> ips) {
        waitingForIp = false;
        sawSeenHeader = false;
        String user = pendingPlayer;
        pendingPlayer = "";

        // For Smart PH (7.0.0-Volt opens a Book GUI), don't auto-overwrite the open user book;
        // instead print clickable [PH <user>] and [PH <ip>] buttons in chat so you can open each book one by one.
        if (activeMode == Mode.PH) {
            MutableComponent msg = Component.literal("[Smart PH] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                    .append(Component.literal(user + ": ").withStyle(ChatFormatting.WHITE));
            if (!user.isBlank()) {
                msg.append(phBtn("[PH " + user + "]", "/ph " + user + " 1", ChatFormatting.AQUA));
            }
            int count = 0;
            for (String ip : ips) {
                if (count >= MAX_IPS_PER_RUN) break;
                msg.append(Component.literal(" "));
                msg.append(phBtn("[PH " + ip + "]", "/ph " + ip + " 1", ChatFormatting.YELLOW));
                count++;
            }
            if (mc.player != null) {
                mc.player.sendSystemMessage(msg);
            }
            toast(mc, "Smart PH: " + count + " IP" + (count == 1 ? "" : "s") + " ready in chat");
            return;
        }

        int count = 0;
        StringBuilder sb = new StringBuilder();
        for (String ip : ips) {
            if (count >= MAX_IPS_PER_RUN) break;
            queue(cmdForIp(activeMode, ip));
            if (count > 0) sb.append(", ");
            sb.append(ip);
            count++;
        }
        toast(mc, activeMode.label + " (" + count + " IP" + (count == 1 ? "" : "s") + "): " + sb);
    }

    private static MutableComponent phBtn(String label, String cmd, ChatFormatting color) {
        return Component.literal(label).withStyle(Style.EMPTY
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.literal("Open PH book: " + cmd).withStyle(color))));
    }

    private static Set<String> extractAllIps(String text) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = IPV4.matcher(text);
        while (m.find()) {
            String ip = m.group(1);
            if (IntelStore.isValidIpOrWildcard(ip)) out.add(ip);
        }
        return out;
    }

    private static boolean isOnline(Minecraft mc, String name) {
        if (mc.getConnection() == null) return false;
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            if (info.getProfile() != null && name.equalsIgnoreCase(info.getProfile().name())) {
                return true;
            }
        }
        return false;
    }

    private static void queue(String cmd) {
        QUEUED_CMDS.addLast(cmd);
    }

    private static void toast(Minecraft mc, String msg) {
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.literal(msg).withStyle(ChatFormatting.AQUA));
        }
    }
}
