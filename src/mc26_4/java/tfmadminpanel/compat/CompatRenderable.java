package tfmadminpanel.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.narration.NarrationTrigger;

public abstract class CompatRenderable implements Renderable, NarratableEntry {
    @Override
    public final void extractRenderState(GuiGraphicsExtractor g) {
        extract(g, g.mouseX(), g.mouseY(), g.partialTicks());
    }

    protected abstract void extract(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick);

    @Override
    public NarrationPriority narrationPriority(NarrationTrigger trigger) {
        return NarrationPriority.NONE;
    }

    @Override
    public void updateNarration(NarrationElementOutput output) {
    }
}
