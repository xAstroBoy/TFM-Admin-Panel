package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remembers the bans you made since the game started, however you made them, and undoes each the way it was made: quietly
 * if it was silent, with the builds if they were rolled back, and without the strike that /noob adds.
 * A ban tool undoes its own last one; see {@link ItemBinds}.
 */
public final class BanUndo {
    /**
     * @param undo the commands that take it back, without a slash
     * @param tool the binds of the tool that made it, see {@link ItemBinds}, or null
     */
    private record Ban(String target, List<String> undo, @Nullable String tool, long at) {
    }

    /** A ban a tool is about to send, or put in chat for you to finish. */
    private record Expected(String tool, String command, long at) {
    }

    private static final Set<String> COMMANDS = Set.of("ban", "gtfo", "tempban", "tban", "noob", "banip", "banname");
    private static final Pattern ALREADY = Pattern.compile("^(\\S+) is already banned\\.$");
    /** The other answers of the server to a ban it didn't make. */
    private static final Set<String> REFUSED = Set.of(
            "Can't find that player. Use /banname to ban an arbitrary name.",
            "The ban could not be saved. An identical ban already exists.",
            "This command cannot be used on other admins.",
            "You cannot IP-ban another admin.",
            "Player not found!",
            "You do not have permission to use this command.",
            "The duration must be greater than zero.",
            "That player is already banished.",
            "Banishments must expire within 24 hours.",
            "Could not determine the player's connection address.",
            "Could not persist the banishment. No restriction was applied.",
            "PacketEvents is not active. Banish was not applied.",
            "Cannot apply a temporary ban because PacketEvents is unavailable.");
    private static final long ANSWER_MS = 5_000L, FINISH_MS = 10 * 60_000L;
    private static final int MOST = 100;

    /** The newest first. */
    private static final Deque<Ban> BANS = new ArrayDeque<>();
    private static final Deque<Expected> EXPECTED = new ArrayDeque<>();

    private BanUndo() {
    }

    static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (!overlay && message != null && !BANS.isEmpty()) answered(IntelStore.stripNoise(message.getString()).trim());
        });
    }

    // ---------------------------------------------------------------- what undoes what

    /** If the command, without its slash, is one that bans. */
    static boolean bans(String command) {
        return COMMANDS.contains(command.trim().split("\\s+", 2)[0].toLowerCase(Locale.ROOT));
    }

    /**
     * The commands that take back a ban, or an empty list if the command isn't a ban of one player or IP.
     *
     * @param command without a slash
     * @param online  the full name of the online player the server takes a typed name for
     */
    static List<String> undoOf(String command, UnaryOperator<String> online) {
        String[] parts = command.trim().split("\\s+");
        if (!bans(parts[0])) return List.of();
        int at = 1;
        Set<String> flags = new java.util.HashSet<>();
        while (at < parts.length && parts[at].startsWith("-")) flags.add(parts[at++].toLowerCase(Locale.ROOT));
        if (at >= parts.length) return List.of();
        String target = parts[at];
        String quiet = flags.contains("-s") ? "-s " : "";
        return switch (parts[0].toLowerCase(Locale.ROOT)) {
            case "ban", "gtfo" -> List.of("unban " + quiet + (flags.contains("-nrb") ? "" : "-r ") + online.apply(target));
            case "banname" -> List.of("unban " + target);
            case "banip" -> {
                if (target.contains("*") || target.contains("/")) yield List.of();
                // /unbanip only takes an IP, and /unban finds the bans on a player's IPs.
                yield List.of(target.matches("[0-9.]+|.*:.*") ? "unbanip " + target : "unban " + online.apply(target));
            }
            default -> {
                String name = online.apply(target);
                String unban = "unban " + quiet + (flags.contains("-rb") ? "-r " : "") + name;
                // Without -b they stay on the server, so the strike it gave them can be taken back.
                yield flags.contains("-b") ? List.of(unban) : List.of(unban, "strikes remove " + name);
            }
        };
    }

    /** How a tool with this command undoes its bans, for its tooltip, or null if it can't. */
    public static @Nullable String hint(String action) {
        String command = action.startsWith("/") ? action.substring(1) : action;
        if (command.contains("{range")) return null;
        if (!command.contains(" ")) command += " x";
        List<String> undo = undoOf(command, name -> name);
        if (undo.isEmpty()) return null;
        return String.join(", ", undo.stream().map(done -> "/" + done.substring(0, done.lastIndexOf(' '))).toList());
    }

    // ---------------------------------------------------------------- remembering

    /** Called before a tool sends a ban or puts it in chat, so the ban counts as made by that tool. */
    static void expect(String tool, String command) {
        EXPECTED.addFirst(new Expected(tool, command.trim(), System.currentTimeMillis()));
        while (EXPECTED.size() > 20) EXPECTED.removeLast();
    }

    /** Called for every command that goes to the server, without its slash. */
    public static void sent(String command) {
        String sent = command.trim();
        String[] parts = sent.split("\\s+");
        String base = parts[0].toLowerCase(Locale.ROOT);
        if (base.equals("unban") || base.equals("unbanip")) {
            // Taken back already, so an undo goes on to the ban before it.
            String target = parts[parts.length - 1];
            BANS.removeIf(ban -> ban.target().equalsIgnoreCase(target));
            return;
        }
        if (!bans(sent)) return;
        long now = System.currentTimeMillis();
        String tool = null;
        EXPECTED.removeIf(expected -> now - expected.at() > FINISH_MS);
        for (Expected expected : EXPECTED) {
            if (!sent.equals(expected.command()) && !sent.startsWith(expected.command() + " ")) continue;
            tool = expected.tool();
            EXPECTED.remove(expected);
            break;
        }
        List<String> undo = undoOf(sent, BanUndo::onlineName);
        if (undo.isEmpty()) return;
        String first = undo.getFirst();
        BANS.addFirst(new Ban(first.substring(first.lastIndexOf(' ') + 1), undo, tool, now));
        while (BANS.size() > MOST) BANS.removeLast();
    }

    /** Forgets a ban the server refused: undoing it would lift one that somebody else made. */
    static void answered(String text) {
        Matcher already = ALREADY.matcher(text);
        String name = already.matches() ? already.group(1) : null;
        if (name == null && !REFUSED.contains(text)) return;
        long now = System.currentTimeMillis();
        for (Ban ban : BANS) {
            if (now - ban.at() > ANSWER_MS) return;
            if (name != null && !ban.target().equalsIgnoreCase(name)) continue;
            BANS.remove(ban);
            return;
        }
    }

    /** The server takes the start of a name for the player online with the shortest one. */
    private static String onlineName(String typed) {
        String best = null, start = typed.toLowerCase(Locale.ROOT);
        for (String name : online()) {
            if (name.equalsIgnoreCase(typed)) return name;
            if (name.toLowerCase(Locale.ROOT).startsWith(start) && (best == null || name.length() < best.length())) best = name;
        }
        return best == null ? typed : best;
    }

    private static List<String> online() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getConnection() == null) return List.of();
        List<String> names = new ArrayList<>();
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) names.add(info.getProfile().name());
        return names;
    }

    // ---------------------------------------------------------------- undoing

    /** The commands that undo the last ban of this tool, or of any with null. It's forgotten then, so the next call goes one further back. */
    static @Nullable List<String> takeLast(@Nullable String tool) {
        for (Ban ban : BANS) {
            if (tool != null && !tool.equals(ban.tool())) continue;
            BANS.remove(ban);
            return ban.undo();
        }
        return null;
    }

    /** Undoes the last ban made with this tool, or with anything if it's null. */
    static void undo(Minecraft mc, @Nullable String tool) {
        if (mc.player == null) return;
        List<String> undo = takeLast(tool);
        if (undo == null) {
            if (tool == null) {
                String target = AdminPresets.targetPlayer == null ? "" : AdminPresets.targetPlayer.trim();
                ChatPrefill.prefillLiteral(mc, "/unban -r " + target);
            }
            mc.player.sendOverlayMessage(Component.literal(tool == null ? "No ban of yours since the game started. Type who to unban"
                    : "This tool has no ban to undo. For older ones, use /unban").withStyle(ChatFormatting.YELLOW));
            return;
        }
        List<String> names = online();
        for (String command : undo) {
            String target = command.substring(command.lastIndexOf(' ') + 1);
            // Strikes can only be changed while they're online.
            if (command.startsWith("strikes ") && names.stream().noneMatch(target::equalsIgnoreCase)) continue;
            AdminPresets.enqueue(command);
        }
        mc.player.sendOverlayMessage(Component.literal("Undoing: /" + undo.getFirst()).withStyle(ChatFormatting.GREEN));
    }
}
