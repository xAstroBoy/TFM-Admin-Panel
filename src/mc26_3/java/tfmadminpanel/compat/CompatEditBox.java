package tfmadminpanel.compat;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** A text field that draws its own frame under the normal text. */
public abstract class CompatEditBox extends EditBox {
    protected CompatEditBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        extractFrame(g, mouseX, mouseY);
        super.extractWidgetRenderState(g, mouseX, mouseY, partialTick);
    }

    protected abstract void extractFrame(GuiGraphicsExtractor g, int mouseX, int mouseY);
}
