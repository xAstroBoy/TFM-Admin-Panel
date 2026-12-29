package tfmadminpanel.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.DyeColor;

public final class CompatDraw {
    private CompatDraw() {
    }

    /** The bright form of a dye, as glowing text on signs has it. */
    public static int signColor(DyeColor dye) {
        return AbstractSignRenderer.BRIGHT_TEXT_COLORS.pick(dye);
    }

    /** The top left part of a texture. */
    public static void texture(GuiGraphicsExtractor g, Identifier texture, int x, int y, int w, int h, int textureW, int textureH) {
        g.blit(GuiPipeline.TEXTURED, texture, x, y, 0.0F, 0.0F, w, h, textureW, textureH);
    }
}
