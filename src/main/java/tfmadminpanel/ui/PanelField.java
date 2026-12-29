package tfmadminpanel.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import tfmadminpanel.compat.CompatEditBox;

/** The game's own text field, inside the frame the boxes use. Typing, selecting and hints are untouched. */
public class PanelField extends CompatEditBox {
    private final int frameX, frameY, frameW, frameH;

    /** The position and size are those of the frame; the text sits four pixels in, as it does in the game. */
    public PanelField(Font font, int x, int y, int w, int h, Component message) {
        super(font, x + 4, y + (h - 8) / 2, w - 8, 9, message);
        frameX = x;
        frameY = y;
        frameW = w;
        frameH = h;
        setBordered(false);
        // Puts the text where a field without the game's border has it.
        setX(getX());
    }

    @Override
    protected void extractFrame(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        BoxLook.field(g, frameX, frameY, frameW, frameH, isFocused(), inFrame(mouseX, mouseY), PanelButton.ACCENT);
    }

    /** The whole frame takes clicks, not only the text. */
    @Override
    public boolean isMouseOver(double mx, double my) {
        return isActive() && inFrame(mx, my);
    }

    private boolean inFrame(double mx, double my) {
        return mx >= frameX && mx < frameX + frameW && my >= frameY && my < frameY + frameH;
    }
}
