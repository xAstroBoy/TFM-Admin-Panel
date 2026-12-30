package tfmadminpanel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.util.regex.Pattern;

/**
 * Which commands run at once when they're clicked in chat. The game asks first for every command that needs a rank.
 * A player can hide any command in a message, so only those that take you somewhere or look something up are let through.
 */
public final class ClickedCommands {
    private static final String NUMBER = " -?\\d{1,8}(?:\\.\\d{1,5})?";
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

    private ClickedCommands() {
    }

    /** @param command with or without its slash */
    static boolean harmless(String command) {
        return HARMLESS.matcher(command.startsWith("/") ? command.substring(1) : command).matches();
    }

    /** If the game shouldn't ask before it sends this one. Only on TotalFreedom, as elsewhere they could mean something else. */
    public static boolean runsAtOnce(String command) {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        return server != null && ExpelGuard.isTotalFreedom(server.ip) && harmless(command);
    }
}
