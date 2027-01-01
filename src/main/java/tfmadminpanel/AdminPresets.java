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
        public boolean hideSignBookInChat = false;
        public boolean passthroughFlaggedSignBook = true;
        public boolean signBookPinned = false;
        public boolean signBookExpanded = false;
        public boolean phHudExpanded = false;
        public int signBookX = -1;
        public int signBookY = 6;
        public int signBookW = 310;
        public int signBookH = 210;
        public float signBookScale = 0.85F;
        /** The box with the commands from /cmdspy. */
        public boolean cmdSpyOverlayEnabled = false;
        public boolean hideCmdSpyInChat = true;
        public boolean cmdSpyPinned = false;
        public boolean cmdSpyExpanded = true;
        public int cmdSpyX = -1;
        public int cmdSpyY = 70;
        public int cmdSpyW = 310;
        public int cmdSpyH = 180;
        public float cmdSpyScale = 0.75F;
        public boolean phHudEnabled = true;
        public boolean phBookTakeover = true;
        public int phHudX = -1;
        public int phHudY = 38;
        public int phHudW = 360;
        public int phHudH = 0; // 0 = fit the records
        public float phHudScale = 0.85F;
        public boolean muteChatReactionSounds = true;
        public boolean buildDetectorEnabled = true;
        public boolean banHammerEnabled = true;
        public boolean whackCommandEnabled = false;
        public String whackCommand = "gtfo {player}";
        public boolean whackPrefill = true;
        /** One of {@link ExpelGuard#MODES}. */
        public String knockbackGuard = "off";
        /** Blocks /crash and /rotate, see {@link CrashGuard}. */
        public boolean crashGuard = false;
        /** Whether suggestions in chat wait for Tab instead of showing while typing. */
        public boolean suggestionsOnTab = false;
        /** What happens to chat in another language, one of {@link ChatTranslator#MODES}. */
        public String chatTranslate = "button";
        /** The single signs in the toolkit tab, one of {@link tfmadminpanel.toolkit.Toolkit#SINGLE_SIGNS}. */
        public String singleSigns = "both";
        /** Whether the toolkit tab has the shulker boxes with kits. */
        public boolean toolkitKits = false;
        /** Hashes of binds on items that were allowed before binds moved to this computer, see {@link ItemBinds#mayRun}. */
        public List<String> trustedBinds = new ArrayList<>();
        /** Offline players whose coins are to be taken, see {@link Confiscate}. */
        public List<String> confiscateLater = new ArrayList<>();

        public String getRankFilter() {
            return (rankFilter == null || rankFilter.isBlank()) ? "All" : rankFilter;
        }

        public boolean isPrefillMode() {
            return overlayPrefillMode == null || overlayPrefillMode;
        }
    }

    public record PolicyReason(int category, String shortLabel, String reasonText, String keywords) {
        /** A keyword being typed ("grief"), or any part of the rule itself. */
        public boolean matches(String typed) {
            String t = typed.toLowerCase(java.util.Locale.ROOT).strip();
            if (t.isEmpty() || reasonText.toLowerCase(java.util.Locale.ROOT).contains(t)) return true;
            for (String word : (keywords + " " + shortLabel.toLowerCase(java.util.Locale.ROOT)).split(" ")) {
                if (word.startsWith(t)) return true;
            }
            return false;
        }

    }

    /** Official TotalFreedom Server Conduct Policy (22 Dec 2026). */
    public static final List<PolicyReason> POLICY_REASONS = List.of(
            // Category I — Permanent Bannable Offenses
            new PolicyReason(1, "Crash / Harm Server", "Category I. Rule 1. Attempts at harming (or crashing) the server", "crash lag server attack"),
            new PolicyReason(1, "Repeated / Bypassing", "Category I. Rule 2. Repeated acts of rule breaking (recurring category 2-3 offenses or punishment bypassing)", "bypass evade evasion repeat"),
            new PolicyReason(1, "DDoS / DOX / SWAT", "Category I. Rule 3. Attempting to DDoS, DOX, SWAT or otherwise invoke serious harm upon an [ex]member of the community", "ddos dox swat"),
            new PolicyReason(1, "Illegal / Fed Crime", "Category I. Rule 4. Committing or threatening to commit a crime that violates any United States federal or International law", "crime illegal law"),
            new PolicyReason(1, "Illicit / NSFW Links", "Category I. Rule 5. Posting links to explicit, illicit or malicious content", "link porn gore nsfw malicious"),

            // Category II — Temporary Bannable Offenses (3s to 24h)
            new PolicyReason(2, "Griefing", "Category II. Rule 1. Modifying other players' builds without the permission of the original builder", "grief griefing build"),
            new PolicyReason(2, "Tricking Players", "Category II. Rule 2. Tricking or otherwise attempting to trick players into breaking a rule", "trick tricking"),
            new PolicyReason(2, "Spam / Filter Evasion", "Category II. Rule 3. Trying to evade spam filters or using commands (such as /broadcast) to spam", "spam filter broadcast"),
            new PolicyReason(2, "Harm / Self-Harm Threat", "Category II. Rule 4. (In earnest) making threats to self-harm or to harm another individual", "threat selfharm self-harm"),
            new PolicyReason(2, "E-Dating / PDA", "Category II. Rule 5. Using the server to display public affection / e-dating", "edating e-dating pda dating"),
            new PolicyReason(2, "Impersonation", "Category II. Rule 6. Impersonating other players or administrators", "impersonate impersonation imposter"),
            new PolicyReason(2, "Harassment / Grooming", "Category II. Rule 7. Sexually charged attitudes towards other players, grooming, social manipulation, exploitation or sexual harassment", "harass harassment groom grooming sexual"),
            new PolicyReason(2, "Repeated Cat III", "Category II. Rule 8. Repeated offenses from Category III (Minor Offenses)", "repeat minor"),

            // Category III — Minor Offenses (Warn / Smite / Mute / BlockCmd)
            new PolicyReason(3, "Trolling / Nuisance", "Category III. Rule 1. Going out of your way to be a nuisance to other players (trolling)", "troll trolling nuisance annoying"),
            new PolicyReason(3, "Slurs", "Category III. Rule 2. Going out of your way to use racial/ethnic/other forms of slurs", "slur slurs racism racist"),
            new PolicyReason(3, "Interfering w/ Admin", "Category III. Rule 3. Interfering with an administrator trying to do their job", "interfere interfering admin"),
            new PolicyReason(3, "Fake Admin Tag", "Category III. Rule 4. Having a nickname or tag that (falsely) implies some affiliation with the administration team", "tag nickname nick fake"),
            new PolicyReason(3, "Excessive Advertising", "Category III. Rule 5. Using the server as a platform to advertise your own in excessive fashion", "advertise advertising ad"),
            new PolicyReason(3, "Explicit Chat / RP", "Category III. Rule 6. Excessively explicit lines of conversation and/or roleplay", "explicit erp roleplay"),
            new PolicyReason(3, "Inappropriate Build", "Category III. Rule 7. Creating builds that resemble genitalia or similar", "genital penis inappropriate"),
            new PolicyReason(3, "Unsafe Personal Info", "Category III. Rule 8. Posting information that threatens the safety of yourself or others", "doxx info address personal"),
            new PolicyReason(3, "Rule-Breaking Bot", "Category III. Rule 9. Bot breaking the conduct policy", "bot bots")
    );

    /** The category of {@link #SMITE_REASONS}, which aren't rules. */
    public static final int SMITE_CATEGORY = 4;

    /** Short reasons for a smite or a warning, worded the way admins type them, the most common first. */
    public static final List<PolicyReason> SMITE_REASONS = List.of(
            smite("Creative PvP", "can we not pvp in creative mode?", "creative gmc pvp kill killing"),
            smite("God mode PvP", "turn off /god while in pvp", "god godmode pvp"),
            smite("Command spam", "stop with the command spam", "spam commands"),
            smite("Minor grief", "minor griefing", "grief griefing"),
            smite("Troll pots", "can we not trollpot?", "trollpot trollpotting potion pots lingering harming"),
            smite("Broadcast spam", "chill with the broadcast", "broadcast spam"),
            smite("Racism", "no racism", "racist slur slurs"),
            smite("E-dating", "no e-dating!", "edating dating"),
            smite("Bothering", "stop bothering other players", "annoying harass nuisance troll"),
            smite("Coin begging", "stop begging for coins", "beg begging money"),
            smite("Creative PvP", "no creative or godmode pvping", "gmc pvp kill"),
            smite("Creative PvP", "no pvp while in creative mode", "gmc pvp kill"),
            smite("Builds", "dont edit other ppl builds", "grief griefing build"),
            smite("Spam", "chill with the spam", "chat spam"),
            smite("Potions", "chill out with the lingering pots", "potion trollpot"),
            smite("Mob spam", "too many mobs, chill", "entity spawn egg spam"),
            smite("Teleport spam", "stop spamming tp requests", "tpa teleport"),
            smite("Bothering", "leave when you're asked to", "asked annoying nuisance"),
            smite("Inventories", "dont fill other player's inventories", "inventory items"),
            smite("Mean talk", "we dont tolerate that kind of talk", "toxic insult swearing language"),
            smite("Mean talk", "quit the trashtalk, last warning", "toxic insult"),
            smite("Mean talk", "dont tell people to hurt themselves", "threat kys selfharm"),
            smite("Private info", "never ask where a person lives", "address location personal info"),
            smite("Fake admin", "dont pose as a admin", "impersonate impersonation staff"),
            smite("Impersonation", "dont pretend to be someone else", "impersonate copy nick"),
            smite("Spleef", "no cheating in spleef", "cheater cheat game"),
            smite("Rules", "please try to follow the rules", "rule"));

    private static PolicyReason smite(String label, String reason, String keywords) {
        return new PolicyReason(SMITE_CATEGORY, label, reason, keywords);
    }

    public static List<PolicyReason> reasonsForCategory(int category) {
        if (category == SMITE_CATEGORY) return SMITE_REASONS;
        List<PolicyReason> out = new ArrayList<>();
        for (PolicyReason pr : POLICY_REASONS) {
            if (pr.category == category) out.add(pr);
        }
        return out;
    }

    // Shared live state between ChatMacroOverlay and AdminPanelScreen
    public static String targetPlayer = "";
    public static String reason = "";
    public static String duration = "";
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
        return script != null && (script.contains("{player}") || script.contains("{range") || script.contains("{ip}"));
    }

    /** True if the script needs the target's IP address and it isn't known yet. */
    public static boolean missesIp(String script) {
        return script != null && script.contains("{ip}") && IntelStore.ipFor(targetPlayer).isEmpty();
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
                    if (data.reasons == null) data.reasons = defaultReasons();
                    // Drop the old built-in "Cat II: ..." wording, replaced by the policy rules.
                    data.reasons.removeIf(saved -> saved == null || saved.matches("Cat I{1,3}: .*"));
                    // On its own, /toggle only shows the setting.
                    for (Macro macro : data.macros) {
                        if (macro != null && macro.commands != null) {
                            macro.commands = macro.commands.replaceAll("(?m)^/?toggle requiremovement$", "settings set requiremovement true");
                        }
                    }
                    // Temporary bans end after 24 hours at most.
                    if (data.durations != null) data.durations.removeAll(List.of("3d", "7d", "30d"));
                    if (data.durations == null || data.durations.isEmpty()) data.durations = defaultDurations();
                    if (data.overlayPrefillMode == null) data.overlayPrefillMode = true;
                    if (data.trustedBinds == null) data.trustedBinds = new ArrayList<>();
                    if (data.confiscateLater == null) data.confiscateLater = new ArrayList<>();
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
        d.macros.add(new Macro("Anti-Spambot Lock", "stfu all\ncleanchat\nsettings set requiremovement true", false, true));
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
        // The policy rules are suggested on their own; this list is for reasons the admin saves.
        return new ArrayList<>();
    }

    private static List<String> defaultDurations() {
        return new ArrayList<>(List.of("3s", "5m", "10m", "30m", "1h", "6h", "12h", "24h"));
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
                    .replace("{ip}", IntelStore.ipFor(player))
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
        if (script != null && script.contains("{ip}") && IntelStore.ipFor(player).isEmpty()) return 0;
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
                    .replace("{ip}", IntelStore.ipFor(player))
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
        CoinShare.tick(mc);
        Confiscate.tick(mc);
        CoinGrab.tick(mc);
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
        // The Mob Zapper used to say it this way, and TotalFreedom refuses commands with a prefix.
        if (command.startsWith("minecraft:kill ")) command = command.substring("minecraft:".length());
        command = removesMob(command);
        if (!command.isBlank()) QUEUE.addLast(command);
    }

    /**
     * TotalFreedom's /kill only takes player names. For {@code kill <uuid of a mob>} this gives the command that does the
     * same there: without health the game removes the mob on its next tick, and no totem helps against it.
     */
    private static String removesMob(String command) {
        if (!command.startsWith("kill ")) return command;
        java.util.UUID id;
        try {
            id = java.util.UUID.fromString(command.substring("kill ".length()).trim());
        } catch (IllegalArgumentException notAnId) {
            return command;
        }
        var level = Minecraft.getInstance().level;
        var entity = level == null ? null : level.getEntity(id);
        boolean mob = entity instanceof net.minecraft.world.entity.LivingEntity && !(entity instanceof net.minecraft.world.entity.player.Player);
        return mob ? "data merge entity " + id + " {Health:0f,DeathTime:19s}" : command;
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
