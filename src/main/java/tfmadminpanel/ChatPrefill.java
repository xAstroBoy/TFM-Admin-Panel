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
    private ChatPrefill() {
    }

    public static String prefill(Minecraft mc, String script) {
        String resolved = AdminPresets.resolveFirst(mc, script,
                AdminPresets.targetPlayer, AdminPresets.reason,
                AdminPresets.duration, AdminPresets.coTime, AdminPresets.coRadius);
        if (resolved.isEmpty()) return "";
        String line = resolved.startsWith("/") ? resolved : "/" + resolved;
        if (script != null && script.endsWith(" ")) line = line + " ";

        Screen current = mc.gui.screen();
        if (current instanceof ChatScreen chat) {
            for (GuiEventListener child : chat.children()) {
                if (child instanceof EditBox box) {
                    box.setValue(line);
                    box.moveCursorToEnd(false);
                    chat.setFocused(box);
                    return line;
                }
            }
        }
        mc.gui.setScreen(new ChatScreen(line, false));
        return line;
    }
}
