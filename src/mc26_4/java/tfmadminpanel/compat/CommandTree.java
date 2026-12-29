package tfmadminpanel.compat;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.multiplayer.ClientPacketListener;

public final class CommandTree {
    private CommandTree() {
    }

    /** Every command the server told the client about. */
    public static CommandNode<?> root(ClientPacketListener connection) {
        return connection.commandSuggestions().parse("", connection.getSuggestionsProvider()).parseResults().getContext().getRootNode();
    }
}
