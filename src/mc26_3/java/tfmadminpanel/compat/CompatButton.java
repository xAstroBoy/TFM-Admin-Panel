package tfmadminpanel.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.network.chat.Component;

public abstract class CompatButton extends AbstractButton {
    protected CompatButton(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    @Override
    protected final void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        extractButton(g, mouseX, mouseY, partialTick);
    }

    protected abstract void extractButton(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick);

    protected boolean highlighted() {
        return isHoveredOrFocused();
    }
}
