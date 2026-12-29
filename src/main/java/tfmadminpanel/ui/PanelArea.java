package tfmadminpanel.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineEditBox;
import org.jspecify.annotations.Nullable;

/**
 * The frame of the boxes behind the game's text area, which is built without a background of its own.
 * The screen draws this before its widgets, so the text is drawn over it.
 */
public class PanelArea {
    private final int x, y, w, h;
    private @Nullable MultiLineEditBox box;

    public PanelArea(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    /** The text area this is the frame of. */
    public MultiLineEditBox hold(MultiLineEditBox box) {
        this.box = box;
        return box;
    }

    public void extract(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (box == null) return;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        BoxLook.field(g, x, y, w, h, box.isFocused(), hover, PanelButton.ACCENT);
    }
}
