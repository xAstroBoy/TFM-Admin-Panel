package tfmadminpanel;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.Minecraft;
import tfmadminpanel.compat.CommandTree;

import java.util.Locale;

/**
 * Which commands the server really has. It sends the list of all commands the player may use, of every plugin,
 * when they join and when their rank changes. Nothing is offered for a command that isn't in it.
 */
final class ServerCommands {
    private ServerCommands() {
    }

    /** @param command without the slash that opens chat, so WorldEdit's start with one */
    static boolean missing(String command) {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.getConnection() != null && missing(CommandTree.root(mc.getConnection()), command);
    }

    static boolean missing(CommandNode<?> root, String command) {
        // Nothing arrived yet, or the server keeps its list to itself.
        if (root.getChildren().isEmpty()) return false;
        String name = command.trim().split(" ", 2)[0].toLowerCase(Locale.ROOT);
        return root.getChild(name) == null && root.getChild(name.substring(name.indexOf(':') + 1)) == null;
    }

    /** For the command list: TotalFreedom's own are checked against its source, the other plugins' against the server. */
    static boolean hidden(TfmCommands.CmdEntry entry) {
        return CommandArgs.at("/" + entry.name().split(" ", 2)[0] + " ") == null && missing(entry.name());
    }
}
