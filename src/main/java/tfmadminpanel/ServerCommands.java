package tfmadminpanel;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.CommandTree;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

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

    /**
     * What the server's own list has at one spot of a command.
     *
     * @param words subcommands and flags this player may use there, in lower case
     * @param args  if something else can go there, too, such as a player
     */
    record Here(Set<String> words, boolean args) {
    }

    /** @param line a command up to the cursor, with or without its slash. Null if the server takes nothing there or didn't say. */
    static @Nullable Here at(String line) {
        Minecraft mc = Minecraft.getInstance();
        return mc == null || mc.getConnection() == null ? null : at(CommandTree.root(mc.getConnection()), line);
    }

    static @Nullable Here at(CommandNode<?> root, String line) {
        String[] words = (line.startsWith("/") ? line.substring(1) : line).split(" ", -1);
        CommandNode<?> node = root;
        for (int i = 0; i < words.length - 1; i++) {
            CommandNode<?> next = null, argument = null;
            for (CommandNode<?> child : node.getChildren()) {
                if (!(child instanceof LiteralCommandNode<?>)) argument = argument == null ? child : argument;
                else if (child.getName().equalsIgnoreCase(words[i])) next = child;
            }
            if (next == null) next = argument;
            if (next == null) return null;
            // An alias points to the command it stands for.
            node = next.getRedirect() == null ? next : next.getRedirect();
        }
        Set<String> names = new LinkedHashSet<>();
        boolean args = false;
        for (CommandNode<?> child : node.getChildren()) {
            if (child instanceof LiteralCommandNode<?>) names.add(child.getName().toLowerCase(Locale.ROOT));
            else args = true;
        }
        return names.isEmpty() && !args ? null : new Here(names, args);
    }

    /** For the command list:TotalFreedom's own are checked against its source, the other plugins' against the server. */
    static boolean hidden(TfmCommands.CmdEntry entry) {
        return !CommandArgs.knows(entry.name().split(" ", 2)[0]) && missing(entry.name());
    }
}
