package tfmadminpanel;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Programmable admin macros, quick reasons, durations, and throttled command runner.
 * Stored in config/tfmadminpanel/admin_panel.json.
 */
public final class AdminPresets {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final class Macro {
        public String name;
        public String commands;
        public boolean needsPlayer;
        public boolean confirm;

        public Macro() {
        }

        public Macro(String name, String commands, boolean needsPlayer, boolean confirm) {
            this.name = name;
            this.commands = commands;
            this.needsPlayer = needsPlayer;
            this.confirm = confirm;
        }
    }

    public static final class Data {
        public List<Macro> macros = new ArrayList<>();
        public List<String> reasons = new ArrayList<>();
        public List<String> durations = new ArrayList<>();
        public boolean overlayEnabled = false;
        public boolean overlayCollapsed = false;
        public Boolean overlayPrefillMode = true;
        public String rankFilter = "All";
        public int overlayX = -1;
        public int overlayY = 6;
        public int overlayW = 286;
        public int overlayH = 274;
        public float overlayScale = 0.85F;
        public int overlayTab = 0;
        public boolean botDetectorEnabled = true;
        public boolean botAutoBan = false;
        public boolean signBookOverlayEnabled = true;
        public boolean hideSignBookInChat = true;
        public boolean passthroughFlaggedSignBook = true;
        public boolean signBookPinned = false;
        public boolean signBookExpanded = false;
        public boolean phHudExpanded = false;
        public int signBookX = -1;
        public int signBookY = 6;
        public int signBookW = 310;
        public int signBookH = 210;
        public float signBookScale = 0.85F;
        public boolean phHudEnabled = true;
        public boolean phBookTakeover = true;
        public int phHudX = -1;
        public int phHudY = 38;
        public int phHudW = 360;
        public float phHudScale = 0.85F;
        public boolean muteChatReactionSounds = true;
        public boolean buildDetectorEnabled = true;
        public boolean banHammerEnabled = true;
        public boolean whackCommandEnabled = false;
        public String whackCommand = "gtfo {player}";
        public boolean whackPrefill = true;
        /** One of {@link ExpelGuard#MODES}. */
        public String knockbackGuard = "off";
        /** Hashes of the item binds that may run, see {@link ItemBinds#isTrusted}. */
        public List<String> trustedBinds = new ArrayList<>();

        public String getRankFilter() {
            return (rankFilter == null || rankFilter.isBlank()) ? "All" : rankFilter;
        }

        public boolean isPrefillMode() {
            return overlayPrefillMode == null || overlayPrefillMode;
        }
    }

    public record PolicyReason(int category, String shortLabel, String reasonText) {
    }

    /** Official TotalFreedom Server Conduct Policy (2 July 2026). */
    public static final List<PolicyReason> POLICY_REASONS = List.of(
            // Category I — Permanent Bannable Offenses
            new PolicyReason(1, "Crash / Harm Server", "Cat I: Attempts at harming or crashing the server"),
            new PolicyReason(1, "Repeated / Bypassing", "Cat I: Repeated rule breaking / punishment bypassing"),
            new PolicyReason(1, "DDoS / DOX / SWAT", "Cat I: Attempting to DDoS, DOX, SWAT, or invoke serious harm"),
            new PolicyReason(1, "Illegal / Fed Crime", "Cat I: Committing or threatening a federal/international crime"),
            new PolicyReason(1, "Illicit / NSFW Links", "Cat I: Posting explicit, illicit, or malicious links"),

            // Category II — Temporary Bannable Offenses (3s to 24h)
            new PolicyReason(2, "Griefing", "Cat II: Modifying other players' builds without permission"),
            new PolicyReason(2, "Tricking Players", "Cat II: Tricking players into breaking a rule"),
            new PolicyReason(2, "Spam / Filter Evasion", "Cat II: Spamming or evading spam filters"),
            new PolicyReason(2, "Harm / Self-Harm Threat", "Cat II: Making threats of harm or self-harm"),
            new PolicyReason(2, "E-Dating / PDA", "Cat II: Public affection / e-dating"),
            new PolicyReason(2, "Impersonation", "Cat II: Impersonating other players or administrators"),
            new PolicyReason(2, "Harassment / Grooming", "Cat II: Sexual harassment, grooming, or exploitation"),
            new PolicyReason(2, "Repeated Cat III", "Cat II: Repeated Category III (Minor) offenses"),

            // Category III — Minor Offenses (Warn / Smite / Mute / BlockCmd)
            new PolicyReason(3, "Trolling / Nuisance", "Cat III: Going out of your way to be a nuisance (trolling)"),
            new PolicyReason(3, "Slurs", "Cat III: Use of racial, ethnic, or other slurs"),
            new PolicyReason(3, "Interfering w/ Admin", "Cat III: Interfering with an administrator"),
            new PolicyReason(3, "Fake Admin Tag", "Cat III: Nickname/tag falsely implying admin affiliation"),
            new PolicyReason(3, "Excessive Advertising", "Cat III: Excessive advertising"),
            new PolicyReason(3, "Explicit Chat / RP", "Cat III: Excessively explicit chat or roleplay"),
            new PolicyReason(3, "Inappropriate Build", "Cat III: Creating inappropriate / NSFW builds"),
            new PolicyReason(3, "Unsafe Personal Info", "Cat III: Posting unsafe personal information"),
            new PolicyReason(3, "Rule-Breaking Bot", "Cat III: Bot violating the conduct policy")
    );

    public static List<PolicyReason> reasonsForCategory(int category) {
        List<PolicyReason> out = new ArrayList<>();
        for (PolicyReason pr : POLICY_REASONS) {
            if (pr.category == category) out.add(pr);
        }
        return out;
    }

    // Shared live state between ChatMacroOverlay and AdminPanelScreen
    public static String targetPlayer = "";
    public static String reason = "";
    public static String duration = "1h";
    public static boolean silentFlag = false;
    public static boolean rollbackFlag = true;
    public static String coTime = "1h";
    public static String coRadius = "30";

    public static String buildBanCmd() {
        return "ban " + (silentFlag ? "-s " : "") + (!rollbackFlag ? "-nrb " : "") + "{player} {reason}";
    }

    public static String buildNoobCmd() {
        return "noob " + (rollbackFlag ? "-rb " : "") + "{player} {duration} {reason}";
    }

    /** True if the script has a slot that is filled from the target name. */
    public static boolean usesTarget(String script) {
        return script != null && (script.contains("{player}") || script.contains("{range"));
    }

    public static String buildTempbanCmd() {
        return "tempban " + (silentFlag ? "-s " : "") + (rollbackFlag ? "-rb " : "") + "{player} {duration} {reason}";
    }

    /** Converts IPv4 (or player name with a captured IP from /findip or /seen) to /24 range (192.168.1.*). */
    public static String toRange24(String input) {
        if (input == null) return "";
        String resolved = IntelStore.ipFor(input);
        String s = resolved.isEmpty() ? input.trim() : resolved;
        String[] parts = s.split("\\.");
        if (parts.length == 4 && isOctetOrWild(parts[0]) && isOctetOrWild(parts[1]) && isOctetOrWild(parts[2])) {
            return parts[0] + "." + parts[1] + "." + parts[2] + ".*";
        }
        return s;
    }

    /** Converts IPv4 (or player name with a captured IP from /findip or /seen) to TFM's fuzzy /16 range (192.168.*.*). */
    public static String toRange16(String input) {
        if (input == null) return "";
        String resolved = IntelStore.ipFor(input);
        String s = resolved.isEmpty() ? input.trim() : resolved;
        String[] parts = s.split("\\.");
        if (parts.length == 4 && isOctetOrWild(parts[0]) && isOctetOrWild(parts[1])) {
            return parts[0] + "." + parts[1] + ".*.*";
        }
        return s;
    }

    private static boolean isOctetOrWild(String p) {
        if ("*".equals(p)) return true;
        try {
            int v = Integer.parseInt(p);
            return v >= 0 && v <= 255;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static Data data;
    private static final Deque<String> QUEUE = new ArrayDeque<>();
    private static final List<String> HISTORY = new ArrayList<>();
    private static int cooldownTicks;

    private AdminPresets() {
    }

    private static Path file() {
        return LoaderPlatform.configDir().resolve(TfmAdminPanel.MODID).resolve("admin_panel.json");
    }

    public static Data get() {
        if (data == null) load();
        return data;
    }

    public static void load() {
        Path p = file();
        if (Files.isRegularFile(p)) {
            try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                Data loaded = GSON.fromJson(r, Data.class);
                if (loaded != null) {
                    data = loaded;
                    if (data.macros == null) data.macros = new ArrayList<>();
                    if (data.reasons == null || data.reasons.isEmpty()) data.reasons = defaultReasons();
                    if (data.durations == null || data.durations.isEmpty()) data.durations = defaultDurations();
                    if (data.overlayPrefillMode == null) data.overlayPrefillMode = true;
                    if (data.trustedBinds == null) data.trustedBinds = new ArrayList<>();
                    return;
                }
            } catch (Exception e) {
                TfmAdminPanel.LOGGER.warn("Could not load admin_panel.json, using defaults", e);
            }
        }
        data = defaults();
        save();
    }

    public static void resetDefaults() {
        data = defaults();
        save();
    }

    public static void save() {
        if (data == null) return;
        Path p = file();
        try {
            Files.createDirectories(p.getParent());
            try (Writer w = Files.newBufferedWriter(p, StandardCharsets.UTF_8)) {
                GSON.toJson(data, w);
            }
        } catch (IOException e) {
            TfmAdminPanel.LOGGER.warn("Could not save admin_panel.json", e);
        }
    }

    private static Data defaults() {
        Data d = new Data();
        d.reasons = defaultReasons();
        d.durations = defaultDurations();
        d.macros.add(new Macro("Ban + Rollback + Wipe", "ban {player} {reason}\nco rb u:{player} t:{time} r:{radius}\nentitywipe", true, true));
        d.macros.add(new Macro("Anti-Spambot Lock", "stfu all\ncleanchat\ntoggle requiremovement", false, true));
        d.macros.add(new Macro("Emergency Whitelist", "whitelist addall\nwhitelist on\nstfu all", false, true));
        d.macros.add(new Macro("Investigate Player", "findip {player}\npunishmenthistory {player}\npremium {player}", true, false));
        d.macros.add(new Macro("Mute + Clean Chat", "stfu {player} {reason}\ncleanchat", true, false));
        d.macros.add(new Macro("Full Server Cleanup", "entitywipe\nmobpurge\naeclear\ncleanchat", false, false));
        d.macros.add(new Macro("TP + CoreProtect Near", "tp {player}\nco near", true, false));
        d.macros.add(new Macro("All Spies: Ops", "cmdspy ops\nsignspy ops\nbookspy ops\npotionspy ops", false, false));
        d.macros.add(new Macro("All Spies: Off", "cmdspy off\nsignspy off\nbookspy off\npotionspy off", false, false));
        return d;
    }

    private static List<String> defaultReasons() {
        return new ArrayList<>(List.of(
                "Cat II: Modifying other players' builds without permission",
                "Cat II: Spamming or evading spam filters",
                "Cat I: Attempts at harming or crashing the server",
                "Cat III: Going out of your way to be a nuisance (trolling)",
                "Cat I: Repeated rule breaking / punishment bypassing",
                "Cat III: Creating inappropriate / NSFW builds"
        ));
    }

    private static List<String> defaultDurations() {
        return new ArrayList<>(List.of("3s", "5m", "10m", "30m", "1h", "6h", "12h", "24h", "3d", "7d", "30d"));
    }

    public static String resolveFirst(Minecraft mc, String script, String player, String reason, String duration, String time, String radius) {
        if (script == null || script.isBlank()) return "";
        String self = mc.player != null ? mc.player.getGameProfile().name() : "";
        String x = mc.player != null ? String.valueOf(mc.player.blockPosition().getX()) : "0";
        String y = mc.player != null ? String.valueOf(mc.player.blockPosition().getY()) : "64";
        String z = mc.player != null ? String.valueOf(mc.player.blockPosition().getZ()) : "0";
        for (String line : script.split("[\\r\\n;]+")) {
            String cmd = line.trim();
            if (cmd.isEmpty() || cmd.startsWith("#")) continue;
            if (cmd.startsWith("/")) cmd = cmd.substring(1).trim();
            cmd = cmd.replace("{player}", player == null ? "" : player.trim())
                    .replace("{range24}", toRange24(player))
                    .replace("{range16}", toRange16(player))
                    .replace("{reason}", reason == null ? "" : reason.trim())
                    .replace("{duration}", duration == null ? "1h" : duration.trim())
                    .replace("{time}", time == null ? "1h" : time.trim())
                    .replace("{radius}", radius == null ? "30" : radius.trim())
                    .replace("{self}", self)
                    .replace("{x}", x)
                    .replace("{y}", y)
                    .replace("{z}", z)
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!cmd.isEmpty()) return cmd;
        }
        return "";
    }

    public static int run(Minecraft mc, String script, String player, String reason, String duration, String time, String radius) {
        // Never send a command that needs a name without one.
        if (usesTarget(script) && (player == null || player.isBlank())) return 0;
        if (mc.player == null || mc.getConnection() == null || script == null || script.isBlank()) return 0;
        String self = mc.player.getGameProfile().name();
        String x = String.valueOf(mc.player.blockPosition().getX());
        String y = String.valueOf(mc.player.blockPosition().getY());
        String z = String.valueOf(mc.player.blockPosition().getZ());
        int count = 0;
        for (String line : script.split("[\\r\\n;]+")) {
            String cmd = line.trim();
            if (cmd.isEmpty() || cmd.startsWith("#")) continue;
            if (cmd.startsWith("/")) cmd = cmd.substring(1).trim();
            cmd = cmd.replace("{player}", player == null ? "" : player.trim())
                    .replace("{range24}", toRange24(player))
                    .replace("{range16}", toRange16(player))
                    .replace("{reason}", reason == null ? "" : reason.trim())
                    .replace("{duration}", duration == null ? "1h" : duration.trim())
                    .replace("{time}", time == null ? "1h" : time.trim())
                    .replace("{radius}", radius == null ? "30" : radius.trim())
                    .replace("{self}", self)
                    .replace("{x}", x)
                    .replace("{y}", y)
                    .replace("{z}", z)
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!cmd.isEmpty()) {
                QUEUE.addLast(cmd);
                count++;
            }
        }
        tick(mc);
        return count;
    }

    private static boolean chatSession;

    /** Called every client tick by all three loaders. */
    public static void tick(Minecraft mc) {
        ItemBinds.tick(mc);
        ArgOptions.tick();
        // Forget the target once chat closes, so an old name can't be punished by accident.
        // Opening the admin panel from chat keeps it until you leave the panel too.
        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen) {
            chatSession = true;
        } else if (chatSession && !(mc.gui.screen() instanceof tfmadminpanel.ui.AdminPanelScreen)) {
            chatSession = false;
            targetPlayer = "";
        }
        if (mc.player == null || mc.getConnection() == null) {
            QUEUE.clear();
            cooldownTicks = 0;
            return;
        }
        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }
        String next = QUEUE.pollFirst();
        if (next != null) {
            mc.getConnection().sendCommand(next);
            HISTORY.addFirst("/" + next);
            while (HISTORY.size() > 30) HISTORY.removeLast();
            cooldownTicks = 4;
        }
    }

    /** Sends a finished command (no slash, no variables) once the ones before it are out. */
    static void enqueue(String command) {
        if (!command.isBlank()) QUEUE.addLast(command);
    }

    /** If every queued command has been sent. */
    static boolean allSent() {
        return QUEUE.isEmpty();
    }

    public static String lastCommand() {
        return HISTORY.isEmpty() ? "" : HISTORY.getFirst();
    }

    public static Component statusMessage(int queued) {
        if (queued <= 0) return Component.literal("Nothing to run");
        return queued == 1 ? Component.literal("Ran: " + lastCommand())
                : Component.literal("Queued " + queued + " commands");
    }
}
