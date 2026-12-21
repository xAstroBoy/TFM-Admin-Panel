package tfmadminpanel.ui;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import tfmadminpanel.compat.CompatWidget;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.ArrayList;
import java.util.List;

/**
 * Coordinates Z-order (top-to-bottom) click, release, scroll, and hover-tooltip isolation
 * across all floating TFM overlays attached to ChatScreen (ChatMacroOverlay, SignBookOverlay, PunishmentHudOverlay).
 */
public final class OverlayStack {
    private static final List<CompatWidget> STACK = new ArrayList<>();
    private static Screen activeScreen;

    private OverlayStack() {}

    public static void attach(Screen screen, List<CompatWidget> bottomToTop) {
        activeScreen = screen;
        STACK.clear();
        STACK.addAll(bottomToTop);

        LoaderPlatform.onScreenClick(screen, (s, ev) -> dispatchClick(s, ev));
        LoaderPlatform.onScreenRelease(screen, (s, ev) -> dispatchRelease(s, ev));
        LoaderPlatform.onScreenScroll(screen, (s, mx, my, dx, dy) -> dispatchScroll(s, mx, my, dx, dy));
    }

    /** Returns true if any TFM overlay drawn ABOVE {@code self} covers (mx, my). */
    public static boolean isCovered(CompatWidget self, double mx, double my) {
        int idx = STACK.indexOf(self);
        if (idx < 0) return false;
        for (int i = idx + 1; i < STACK.size(); i++) {
            CompatWidget above = STACK.get(i);
            if (above.isOverlayVisible() && above.isMouseOver(mx, my)) {
                return true;
            }
        }
        return false;
    }

    /** Restores keyboard focus to the ChatScreen's EditBox so typing never stops working after clicking an overlay. */
    public static void restoreChatFocus(Screen screen) {
        if (screen == null) return;
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox box) {
                screen.setFocused(box);
                return;
            }
        }
    }

    private static boolean dispatchClick(Screen screen, MouseButtonEvent ev) {
        if (screen != activeScreen) return false;
        // Iterate TOP-to-BOTTOM so the topmost visible overlay wins and blocks everything underneath.
        for (int i = STACK.size() - 1; i >= 0; i--) {
            CompatWidget w = STACK.get(i);
            if (!w.isOverlayVisible()) continue;
            if (w.mouseClicked(ev, false)) {
                return true;
            }
        }
        return false;
    }

    private static boolean dispatchRelease(Screen screen, MouseButtonEvent ev) {
        if (screen != activeScreen) return false;
        boolean handled = false;
        for (int i = STACK.size() - 1; i >= 0; i--) {
            CompatWidget w = STACK.get(i);
            if (w.mouseReleased(ev)) {
                handled = true;
            }
        }
        return handled;
    }

    private static boolean dispatchScroll(Screen screen, double mx, double my, double dx, double dy) {
        if (screen != activeScreen) return false;
        for (int i = STACK.size() - 1; i >= 0; i--) {
            CompatWidget w = STACK.get(i);
            if (!w.isOverlayVisible()) continue;
            if (w.mouseScrolled(mx, my, dx, dy)) {
                return true;
            }
        }
        return false;
    }
}
