package tfmadminpanel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which commands run at once when they're clicked in chat. The game asks first for every command that needs a rank.
 * A player can hide any command in a message, so only those that take you somewhere or look something up are let through.
 */
public final class ClickedCommands {
    private static final String NUMBER = " -?\\d{1,8}(?:\\.\\d{1,17})?";
    /** What /potionspy's "click to teleport" runs: how Essentials wanted it, which Sundries refuses. */
    private static final Pattern ESSENTIALS_TPPOS = Pattern.compile("tppos(" + NUMBER + NUMBER + NUMBER + ")" + NUMBER + NUMBER + " ([A-Za-z0-9_-]{1,64})");
    private static final String NAME = " [A-Za-z0-9_.:]{1,45}";
    private static final Pattern HARMLESS = Pattern.compile("(?:"
            + "tppos(?:" + NUMBER + "){3}"
            + "|co (?:teleport|tp) [A-Za-z0-9_:-]{1,64}(?:" + NUMBER + "){2,3}"
            + "|co (?:l|lookup|page|near)(?: [^\\n]{1,200})?"
            // With one name only you are moved, with two someone else is.
            + "|(?:tp|teleport|tp2p|tpo|tpoffline)" + NAME
            + "|(?:whois|seen|findip|ips|ip|baninfo|premium|invsee|openinv|openender|wallet|bal|playtime|getpos)" + NAME
            + "|(?:ph|punishmenthistory)" + NAME + "(?: \\d{1,4})?"
            + "|alts (?:player|ip)" + NAME
            + "|report list(?:" + NAME + ")?(?: \\d{1,4})?"
            + ")", Pattern.CASE_INSENSITIVE);

    private static final int MOST_OWN = 500;
    /** What the panel's own buttons run, without the slash. Nobody else can get a command in here. */
    private static final Set<String> OWN = ConcurrentHashMap.newKeySet();

    private ClickedCommands() {
    }

    /** Lets a command of one of the panel's own buttons run without a question. Only for this exact command. */
    static void own(String command) {
        if (OWN.size() >= MOST_OWN) OWN.clear();
        OWN.add(command.startsWith("/") ? command.substring(1) : command);
    }

    /**
     * @param command with or without its slash
     * @return what to send without a question, without the slash, or null if the game should ask as usual
     */
    static @Nullable String harmless(String command) {
        String plain = command.startsWith("/") ? command.substring(1) : command;
        Matcher old = ESSENTIALS_TPPOS.matcher(plain);
        if (old.matches()) return "co teleport " + old.group(2) + old.group(1);
        return HARMLESS.matcher(plain).matches() ? plain : null;
    }

    /** As {@link #harmless}, and the panel's own buttons, but only on TotalFreedom, as elsewhere the commands could mean something else. */
    public static @Nullable String atOnce(String command) {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        if (server == null || !ExpelGuard.isTotalFreedom(server.ip)) return null;
        String plain = command.startsWith("/") ? command.substring(1) : command;
        return OWN.contains(plain) ? plain : harmless(command);
    }
}
