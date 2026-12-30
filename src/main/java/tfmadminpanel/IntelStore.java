package tfmadminpanel;

import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Automatically extracts and remembers usernames (including offline players) and IPv4 addresses
 * from TFM/Sundries command output (/findip, /seen, /whois, /alts, /baninfo, /ph, bans, joins, chat).
 */
public final class IntelStore {
    private static final Pattern IPV4 = Pattern.compile("(?<![\\d.])((?:\\d{1,3}\\.){3}\\d{1,3}|(?:\\d{1,3}\\.){2,3}\\*(?:\\.\\*)?)(?![\\d.])");
    private static final Pattern UUID_PAT = Pattern.compile("\\b([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\b");
    private static final Pattern URL_PAT = Pattern.compile("(https?://[^\\s<>\"']+)");
    private static final Pattern COORDS_XYZ = Pattern.compile("x\\s*[:=]?\\s*(-?\\d+)[/,\\s]+y\\s*[:=]?\\s*(-?\\d+)[/,\\s]+z\\s*[:=]?\\s*(-?\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COORDS_PLAIN = Pattern.compile("(?:^|[\\s(\\[:])(-?\\d{1,7})\\s*,\\s*(-?\\d{1,4})\\s*,\\s*(-?\\d{1,7})(?:$|[\\s)\\]])");
    private static final Pattern CMD_PAT = Pattern.compile("(?:^|:\\s+|command:\\s+|issued server command:\\s+)(/[A-Za-z][A-Za-z0-9_:-]*(?:\\s+[^\\r\\n]*)?)$");
    private static final Pattern FINDIP = Pattern.compile("^([A-Za-z0-9_]{3,16})'s IP\\(s\\):\\s*(.+)$");
    private static final Pattern HISTORY = Pattern.compile("^History for ([A-Za-z0-9_.*:]{3,32}) \\(");
    private static final Pattern PH_ENTRY = Pattern.compile("^\\d+\\.\\s+\\d{2}/\\d{2}/\\d{2}\\s+\\S+\\s+by\\s+([A-Za-z0-9_]{3,16})\\b");
    /** "Name has been offline for 3d 4h 12m.", the first line of Sundries' /seen. Its IP and UUID follow on their own lines. */
    static final Pattern SEEN = Pattern.compile("^([A-Za-z0-9_]{1,16}) has been (?:online|offline) for ");
    /** Admins see a vanished admin's with [fake] or [vanished] in front. */
    private static final Pattern JOIN_LEAVE = Pattern.compile("^(?:\\[(?:[+-]|fake|vanished)\\]\\s*)?[^A-Za-z0-9_]*([A-Za-z0-9_]{3,16})\\s+(?:has\\s+)?(?:joined|left) the game");
    private static final Pattern COREPROTECT_ROW = Pattern.compile("^[\\d.]+/[smhd]\\s+ago\\s+[+-]\\s+([A-Za-z0-9_]{3,16})\\s+");
    private static final Pattern EDIT_ACTION = Pattern.compile("^([A-Za-z0-9_]{3,16})\\s+(?:edited sign|edited book|signed book|threw a)\\b");
    private static final Pattern MSG_FROM = Pattern.compile("^\\[([A-Za-z0-9_]{3,16}) -> you\\]");
    /** "New mail from Name. [Read]" and "#3 [new] Name (2h 5m ago): hi" in /mail. The writer is often offline. */
    private static final Pattern MAIL = Pattern.compile("^(?:New mail from |#\\d+ (?:\\[new\\] )?)([A-Za-z0-9_]{3,16})(?:\\.| \\()");
    private static final Pattern MSG_TO =Pattern.compile("^\\[you -> ([A-Za-z0-9_]{3,16})\\]");
    private static final Pattern ACTION_PLAYER = Pattern.compile(
            "(?:Banning|Temporarily banning|Unbanning|Kicking|Muting|Unmuting|Smiting|Warning|Freezing|Unfreezing|Caging|Uncaging|Locking up|Deopping|Opping)\\s+([A-Za-z0-9_]{3,16})\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANGLE_CHAT = Pattern.compile("<~?([A-Za-z0-9_]{3,16})\\*?>\\s");
    private static final Pattern COLON_CHAT = Pattern.compile("(?:^|\\s)([A-Za-z0-9_]{3,16}):\\s");

    private static final Map<String, String> PLAYER_TO_IP = new LinkedHashMap<>();
    private static final Map<String, LinkedHashSet<String>> PLAYER_TO_ALL_IPS = new LinkedHashMap<>();
    private static final Map<String, String> IP_TO_PLAYER = new LinkedHashMap<>();
    private static final Map<String, String> PLAYER_TO_UUID = new LinkedHashMap<>();
    private static final Map<String, String> UUID_TO_PLAYER = new LinkedHashMap<>();
    private static final LinkedHashSet<String> RECENT_PLAYERS = new LinkedHashSet<>();
    private static final LinkedHashSet<String> RECENT_IPS = new LinkedHashSet<>();
    private static final LinkedHashSet<String> RECENT_UUIDS = new LinkedHashSet<>();
    private static final LinkedHashSet<String> RECENT_COMMANDS = new LinkedHashSet<>();
    private static final LinkedHashSet<String> RECENT_COORDS = new LinkedHashSet<>();

    private static String lastSubjectPlayer = "";
    private static long lastSubjectTime = 0L;

    private IntelStore() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null) return;
            ingest(message.getString());
        });
    }

    public static synchronized void ingest(String raw) {
        if (raw == null || raw.isBlank()) return;
        String line = stripNoise(raw).trim();
        if (line.isEmpty()) return;
        long now = System.currentTimeMillis();

        String linePlayer = null;

        Matcher m = FINDIP.matcher(line);
        if (m.find()) {
            linePlayer = m.group(1);
            setSubject(linePlayer, now);
        }
        if (linePlayer == null) {
            m = SEEN.matcher(line);
            if (m.find()) {
                linePlayer = m.group(1);
                setSubject(linePlayer, now);
            }
        }
        if (linePlayer == null) {
            m = CreativeKillCheck.WHOIS_HEADER.matcher(line);
            if (m.find()) {
                linePlayer = m.group(1);
                setSubject(linePlayer, now);
            }
        }
        if (linePlayer == null) {
            m = HISTORY.matcher(line);
            if (m.find()) {
                String t = m.group(1);
                if (!t.contains(".")) {
                    linePlayer = t;
                    setSubject(linePlayer, now);
                }
            }
        }
        if (linePlayer == null) {
            m = JOIN_LEAVE.matcher(line);
            if (m.find()) linePlayer = m.group(1);
        }
        if (linePlayer == null) {
            m = ACTION_PLAYER.matcher(line);
            if (m.find()) {
                linePlayer = m.group(1);
                setSubject(linePlayer, now);
            }
        }
        if (linePlayer == null) {
            m = ANGLE_CHAT.matcher(line);
            if (m.find()) linePlayer = m.group(1);
        }

        if (linePlayer != null) {
            rememberPlayer(linePlayer);
        }

        // Extract any IPv4 / wildcard IPs on this line
        Matcher ipm = IPV4.matcher(line);
        while (ipm.find()) {
            String ip = ipm.group(1);
            if (isValidIpOrWildcard(ip)) {
                rememberIp(ip);
                String owner = linePlayer;
                if (owner == null && (now - lastSubjectTime) < 3500L && !lastSubjectPlayer.isEmpty()) {
                    owner = lastSubjectPlayer;
                }
                if (owner != null) {
                    String key = owner.toLowerCase(Locale.ROOT);
                    PLAYER_TO_IP.put(key, ip);
                    PLAYER_TO_ALL_IPS.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(ip);
                    IP_TO_PLAYER.put(ip, owner);
                }
            }
        }

        // Extract UUID
        String uuid = extractUuidFromLine(line);
        if (uuid != null) {
            rememberLimited(RECENT_UUIDS, uuid, 40);
            String owner = linePlayer;
            if (owner == null && (now - lastSubjectTime) < 3500L && !lastSubjectPlayer.isEmpty()) {
                owner = lastSubjectPlayer;
            }
            if (owner != null) {
                PLAYER_TO_UUID.put(owner.toLowerCase(Locale.ROOT), uuid);
                UUID_TO_PLAYER.put(uuid.toLowerCase(Locale.ROOT), owner);
            }
        }

        // Extract CommandSpy / command lines
        String cmd = extractCommandFromLine(line);
        if (cmd != null) {
            rememberLimited(RECENT_COMMANDS, cmd, 30);
        }

        // Extract coordinates
        String coords = extractCoordsFromLine(line);
        if (coords != null) {
            rememberLimited(RECENT_COORDS, coords, 30);
        }
    }

    private static void rememberLimited(LinkedHashSet<String> set, String val, int max) {
        set.remove(val);
        set.add(val);
        while (set.size() > max) {
            set.remove(set.iterator().next());
        }
    }

    private static void setSubject(String player, long now) {
        lastSubjectPlayer = player;
        lastSubjectTime = now;
    }

    private static void rememberPlayer(String name) {
        if (name == null || name.length() < 3 || name.length() > 16) return;
        RECENT_PLAYERS.remove(name);
        RECENT_PLAYERS.add(name);
        while (RECENT_PLAYERS.size() > 60) {
            RECENT_PLAYERS.remove(RECENT_PLAYERS.iterator().next());
        }
    }

    private static void rememberIp(String ip) {
        RECENT_IPS.remove(ip);
        RECENT_IPS.add(ip);
        while (RECENT_IPS.size() > 40) {
            RECENT_IPS.remove(RECENT_IPS.iterator().next());
        }
    }

    /** Returns the input if it's already an IP, or the latest captured IP for that player (or "" if none). */
    public static synchronized String ipFor(String playerOrIp) {
        if (playerOrIp == null || playerOrIp.isBlank()) return "";
        String s = playerOrIp.trim();
        if (isValidIpOrWildcard(s)) return s;
        return PLAYER_TO_IP.getOrDefault(s.toLowerCase(Locale.ROOT), "");
    }

    /** Returns all captured IPs for a player (or a singleton list if input is already an IP). */
    public static synchronized List<String> ipsFor(String playerOrIp) {
        if (playerOrIp == null || playerOrIp.isBlank()) return List.of();
        String s = playerOrIp.trim();
        if (isValidIpOrWildcard(s)) return List.of(s);
        LinkedHashSet<String> set = PLAYER_TO_ALL_IPS.get(s.toLowerCase(Locale.ROOT));
        return set == null ? List.of() : new ArrayList<>(set);
    }

    public static synchronized String uuidFor(String player) {
        if (player == null || player.isBlank()) return "";
        return PLAYER_TO_UUID.getOrDefault(player.trim().toLowerCase(Locale.ROOT), "");
    }

    public static synchronized String playerForIp(String ip) {
        if (ip == null || ip.isBlank()) return "";
        return IP_TO_PLAYER.getOrDefault(ip.trim(), "");
    }

    public static synchronized String playerForUuid(String uuid) {
        if (uuid == null || uuid.isBlank()) return "";
        return UUID_TO_PLAYER.getOrDefault(uuid.trim().toLowerCase(Locale.ROOT), "");
    }

    public static synchronized List<String> recentPlayers() {
        List<String> list = new ArrayList<>(RECENT_PLAYERS);
        java.util.Collections.reverse(list);
        return list;
    }

    public static synchronized List<String> recentIps() {
        List<String> list = new ArrayList<>(RECENT_IPS);
        java.util.Collections.reverse(list);
        return list;
    }

    public static synchronized List<String> recentUuids() {
        List<String> list = new ArrayList<>(RECENT_UUIDS);
        java.util.Collections.reverse(list);
        return list;
    }

    public static synchronized List<String> recentCommands() {
        List<String> list = new ArrayList<>(RECENT_COMMANDS);
        java.util.Collections.reverse(list);
        return list;
    }

    public static synchronized List<String> recentCoords() {
        List<String> list = new ArrayList<>(RECENT_COORDS);
        java.util.Collections.reverse(list);
        return list;
    }

    public static synchronized void clearCaptured() {
        RECENT_IPS.clear();
        RECENT_UUIDS.clear();
        RECENT_COMMANDS.clear();
        RECENT_COORDS.clear();
    }

    /** Strips Minecraft § formatting codes, PUA icon glyphs (ChatHeads), and ChatPatches duplicate counters like (x2). */
    public static String stripNoise(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00A7' && i + 1 < s.length()) {
                i++;
                continue;
            }
            if ((c >= '\uE000' && c <= '\uF8FF') || c == '\u200B' || c == '\uFEFF') {
                continue;
            }
            sb.append(c);
        }
        String cleaned = sb.toString().replaceAll("\\[\\s*[A-Za-z0-9_]{1,16}\\s+head\\s*\\]", "");
        cleaned = cleaned.replaceAll(" {2,}", " ").trim();
        return cleaned.replaceAll("\\s*\\(x\\d+\\)$", "");
    }

    /** Strips ChatHeads '[Name head]' fallback text, colors, and trailing junk from a username/IP target. */
    public static String cleanTarget(String raw) {
        if (raw == null) return null;
        String s = stripNoise(raw).trim();
        if (s.isEmpty()) return null;
        if (isValidIpOrWildcard(s)) return s;
        // Take first whitespace-separated token if it looks like a username or IP
        int sp = s.indexOf(' ');
        if (sp > 0) {
            String first = s.substring(0, sp).trim();
            if (!first.isEmpty()) s = first;
        }
        return s.isEmpty() ? null : s;
    }

    public static String extractIpFromLine(String rawLine) {
        List<String> all = extractAllIpsFromLine(rawLine);
        return all.isEmpty() ? null : all.getFirst();
    }

    public static List<String> extractAllIpsFromLine(String rawLine) {
        if (rawLine == null || rawLine.isEmpty()) return List.of();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        Matcher m = IPV4.matcher(stripNoise(rawLine));
        while (m.find()) {
            String ip = m.group(1);
            if (isValidIpOrWildcard(ip)) out.add(ip);
        }
        return new ArrayList<>(out);
    }

    public static String extractUuidFromLine(String rawLine) {
        if (rawLine == null || rawLine.isEmpty()) return null;
        Matcher m = UUID_PAT.matcher(stripNoise(rawLine));
        return m.find() ? m.group(1) : null;
    }

    public static String extractUrlFromLine(String rawLine) {
        if (rawLine == null || rawLine.isEmpty()) return null;
        Matcher m = URL_PAT.matcher(stripNoise(rawLine));
        return m.find() ? m.group(1) : null;
    }

    public static String extractCoordsFromLine(String rawLine) {
        if (rawLine == null || rawLine.isEmpty()) return null;
        String clean = stripNoise(rawLine);
        Matcher m = COORDS_XYZ.matcher(clean);
        if (m.find()) return m.group(1) + " " + m.group(2) + " " + m.group(3);
        m = COORDS_PLAIN.matcher(clean);
        if (m.find()) return m.group(1) + " " + m.group(2) + " " + m.group(3);
        return null;
    }

    public static String extractCommandFromLine(String rawLine) {
        if (rawLine == null || rawLine.isEmpty()) return null;
        String clean = stripNoise(rawLine).trim();
        Matcher m = CMD_PAT.matcher(clean);
        if (m.find()) {
            String cmd = m.group(1).trim();
            if (cmd.length() >= 2 && !isValidIpOrWildcard(cmd.substring(1))) {
                return cmd;
            }
        }
        return null;
    }

    private static final Pattern MSG_CMD_TARGET = Pattern.compile("^/?(?:msg|tell|w|m|whisper|pm)\\s+([A-Za-z0-9_]{3,16})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NICK_BRACKET = Pattern.compile("<~?([^<>]{2,40})>\\s");
    private static final Pattern EXACT_USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    private static final List<Pattern> STRUCTURED_LINE_PATTERNS = List.of(
            FINDIP, SEEN, CreativeKillCheck.WHOIS_HEADER, HISTORY, PH_ENTRY, JOIN_LEAVE, COREPROTECT_ROW, EDIT_ACTION, MSG_FROM, MSG_TO, MAIL, ACTION_PLAYER
    );

    /**
     * Resolves the REAL Minecraft username from a chat Component — even when the player has a /nick!
     * Priority:
     * 1) Structured system/command lines (/ph rows, /seen, /ips, joins/leaves, CoreProtect, sign edits, etc.)
     * 2) Single-line HoverEvent.ShowText (TotalFreedom puts the real username in the nickname hover) or ClickEvent /msg
     * 3) Tab-list display name match for <~Nickname>
     * 4) Plain-text chat / whole-word online & recent player match.
     */
    public static String extractPlayerFromComponent(Component root) {
        if (root == null) return null;
        String raw = stripNoise(root.getString()).trim();

        // 1) Structured lines first so multi-line tooltips (e.g. /ph hover details) never hijack the clicked row
        String structured = matchStructuredLine(raw);
        if (structured != null) return structured;

        // 2) Single-line /nick hover or /msg click event
        String fromStyle = findRealNameInStyles(root);
        if (fromStyle != null && !fromStyle.isBlank()) return fromStyle;

        // 3) Try matching a <~Nickname> against online players' tab-list display names
        Matcher nm = NICK_BRACKET.matcher(raw);
        if (nm.find()) {
            String nick = nm.group(1).replaceAll("\\*+$", "").trim();
            if (!nick.isEmpty()) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.getConnection() != null) {
                    for (PlayerInfo pi : mc.getConnection().getOnlinePlayers()) {
                        Component tab = pi.getTabListDisplayName();
                        if (tab != null) {
                            String cleanTab = stripNoise(tab.getString());
                            if (!cleanTab.isEmpty() && cleanTab.contains(nick)) {
                                String real = pi.getProfile().name();
                                if (real != null && !real.isBlank()) return real;
                            }
                        }
                    }
                }
            }
        }
        return extractPlayerFromLine(raw);
    }

    private static String matchStructuredLine(String cleanLine) {
        for (Pattern p : STRUCTURED_LINE_PATTERNS) {
            Matcher m = p.matcher(cleanLine);
            if (m.find()) {
                String g = m.group(1);
                if (g != null && !g.contains(".") && !isIgnoredWord(g)) return g;
            }
        }
        return null;
    }

    private static String findRealNameInStyles(Component comp) {
        Style style = comp.getStyle();
        if (style != null) {
            // 1) ClickEvent: /msg <realname> or /tell <realname>
            ClickEvent click = style.getClickEvent();
            if (click instanceof ClickEvent.SuggestCommand suggest) {
                Matcher m = MSG_CMD_TARGET.matcher(suggest.command().trim());
                if (m.find() && !isIgnoredWord(m.group(1))) return m.group(1);
            }
            // 2) HoverEvent.ShowText: TotalFreedom shows ONLY the real username (single line) on hover over a /nick!
            // Ignore multi-line tooltips (such as /ph punishment cards or item tooltips).
            HoverEvent hover = style.getHoverEvent();
            if (hover instanceof HoverEvent.ShowText showText) {
                String rawHover = showText.value().getString();
                if (!rawHover.contains("\n") && !rawHover.contains("\r")) {
                    String hText = stripNoise(rawHover).trim();
                    if (EXACT_USERNAME.matcher(hText).matches() && !isIgnoredWord(hText)) {
                        return hText;
                    }
                }
            }
        }
        for (Component sib : comp.getSiblings()) {
            String found = findRealNameInStyles(sib);
            if (found != null) return found;
        }
        return null;
    }

    /** Extracts a username from any chat/command/join/ban line (works for both online and offline players). */
    public static String extractPlayerFromLine(String rawLine) {
        if (rawLine == null || rawLine.isBlank()) return null;
        String line = stripNoise(rawLine).trim();

        String structured = matchStructuredLine(line);
        if (structured != null) return structured;

        Matcher am = ANGLE_CHAT.matcher(line);
        if (am.find()) {
            String g = am.group(1);
            if (g != null && !g.contains(".") && !isIgnoredWord(g)) return g;
        }

        // Check online players next (whole-word match only)
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            for (PlayerInfo pi : mc.getConnection().getOnlinePlayers()) {
                String name = pi.getProfile().name();
                if (name != null && name.length() >= 3 && containsWholeWord(line, name)) {
                    return name;
                }
            }
        }

        // Check recently seen offline players (whole-word match only)
        synchronized (IntelStore.class) {
            for (String p : RECENT_PLAYERS) {
                if (containsWholeWord(line, p)) return p;
            }
        }

        // Fallback: "<Rank> Username: message"
        Matcher cm = COLON_CHAT.matcher(line);
        if (cm.find()) {
            String candidate = cm.group(1);
            if (!isIgnoredWord(candidate)) return candidate;
        }
        return null;
    }

    private static boolean containsWholeWord(String text, String word) {
        if (text == null || word == null || word.isEmpty()) return false;
        int from = 0;
        while ((from = text.indexOf(word, from)) >= 0) {
            boolean leftOk = from == 0 || !isIdentChar(text.charAt(from - 1));
            int end = from + word.length();
            boolean rightOk = end == text.length() || !isIdentChar(text.charAt(end));
            if (leftOk && rightOk) return true;
            from++;
        }
        return false;
    }

    private static boolean isIdentChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    private static boolean isIgnoredWord(String w) {
        String l = w.toLowerCase(Locale.ROOT);
        return l.equals("reason") || l.equals("expires") || l.equals("applied") || l.equals("target")
                || l.equals("type") || l.equals("source") || l.equals("uuid") || l.equals("ip")
                || l.equals("ips") || l.equals("warning") || l.equals("notice") || l.equals("server")
                || l.equals("console") || l.equals("usage") || l.equals("error") || l.equals("sample")
                || l.equals("observed") || l.equals("flatlands") || l.equals("world") || l.equals("admin")
                || l.equals("staff") || l.equals("discord") || l.equals("http") || l.equals("https")
                || l.equals("first") || l.equals("login") || l.equals("address") || l.equals("max")
                || l.equals("coreprotect") || l.equals("matches") || l.equals("confidence") || l.equals("player");
    }

    public static boolean isValidIpOrWildcard(String s) {
        if (s == null || s.isEmpty()) return false;
        String[] parts = s.split("\\.");
        if (parts.length != 4) return false;
        for (String p : parts) {
            if ("*".equals(p)) continue;
            try {
                int v = Integer.parseInt(p);
                if (v < 0 || v > 255) return false;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }
}
