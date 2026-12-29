package tfmadminpanel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;

/**
 * Prefills Minecraft's ChatScreen input box with a resolved /command so the user can edit or press Enter.
 */
public final class ChatPrefill {
    private static final String SLOT = "<name>";

    private ChatPrefill() {
    }

    public static String prefill(Minecraft mc, String script) {
        String player = AdminPresets.targetPlayer;
        if (AdminPresets.usesTarget(script) && (player == null || player.isBlank())) {
            // Keep the name's slot, so the reason can't be read as the player.
            script = script.replace("{range24}", SLOT).replace("{range16}", SLOT);
            player = SLOT;
        }
        if (IntelStore.ipFor(player).isEmpty()) script = script.replace("{ip}", SLOT);
        String resolved = AdminPresets.resolveFirst(mc, script,
                player, AdminPresets.reason,
                AdminPresets.duration, AdminPresets.coTime, AdminPresets.coRadius);
        if (resolved.isEmpty()) return "";
        String line = resolved.startsWith("/") ? resolved : "/" + resolved;
        if (script != null && script.endsWith(" ")) line = line + " ";
        return show(mc, line);
    }

    /** Prefills a command whose variables are already filled in. */
    static void prefillLiteral(Minecraft mc, String command) {
        show(mc, (command.startsWith("/") ? command : "/" + command) + " ");
    }

    /** Starts a chat message, such as with a prefix. */
    static void prefillText(Minecraft mc, String text) {
        show(mc, text + " ");
    }

    private static String show(Minecraft mc, String line) {
        Screen current = mc.gui.screen();
        if (current instanceof ChatScreen chat) {
            for (GuiEventListener child : chat.children()) {
                if (child instanceof EditBox box) {
                    box.setValue(line);
                    box.moveCursorToEnd(false);
                    int slot = line.indexOf(SLOT);
                    if (slot >= 0) {
                        // Highlighted, so typing replaces it.
                        box.setCursorPosition(slot + SLOT.length());
                        box.setHighlightPos(slot);
                    }
                    chat.setFocused(box);
                    return line;
                }
            }
        }
        mc.gui.setScreen(new ChatScreen(line, false));
        return line;
    }
}
