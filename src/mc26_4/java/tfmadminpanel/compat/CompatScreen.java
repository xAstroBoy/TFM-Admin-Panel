package tfmadminpanel.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public abstract class CompatScreen extends Screen {
    protected CompatScreen(Component title) {
        super(title);
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor g) {
        extractScreen(g, g.mouseX(), g.mouseY(), g.partialTicks());
    }

    protected void extractScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        extractWidgets(g, mouseX, mouseY, partialTick);
    }

    protected final void extractWidgets(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g);
    }
}
