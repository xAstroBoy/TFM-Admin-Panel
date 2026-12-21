package tfmadminpanel.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

public abstract class CompatWidget extends AbstractWidget {
    protected CompatWidget(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    @Override
    protected final void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        extractOverlay(g, mouseX, mouseY, partialTick);
    }

    protected abstract void extractOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick);

    public boolean isOverlayVisible() {
        return this.visible;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
    }
}
