package tfmadminpanel.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Quaternionfc;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ui.ScreenFrame;

/** What the game draws or checks at real positions, moved along with a resized screen. */
@Mixin(GuiGraphicsExtractor.class)
public abstract class ScreenFrameGraphicsMixin {
    @Unique private boolean tfmadminpanel$moved;

    @Shadow
    public abstract void entity(EntityRenderState state, float scale, Vector3fc translation, Quaternionfc rotation, @Nullable Quaternionfc camera,
                                int x0, int y0, int x1, int y1);

    @ModifyVariable(method = "containsPointInScissor", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int tfmadminpanel$scissorX(int x) {
        return ScreenFrame.realX(x);
    }

    @ModifyVariable(method = "containsPointInScissor", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int tfmadminpanel$scissorY(int y) {
        return ScreenFrame.realY(y);
    }

    @ModifyVariable(method = "setTooltipForNextFrameInternal*", at = @At("HEAD"), argsOnly = true)
    private ClientTooltipPositioner tfmadminpanel$tooltip(ClientTooltipPositioner positioner) {
        return ScreenFrame.tooltip(positioner);
    }

    /** Mobs and players are drawn on their own and then put at a real place. */
    @Inject(method = "entity", at = @At("HEAD"), cancellable = true)
    private void tfmadminpanel$entity(EntityRenderState state, float scale, Vector3fc translation, Quaternionfc rotation, @Nullable Quaternionfc camera,
                                      int x0, int y0, int x1, int y1, CallbackInfo ci) {
        if (tfmadminpanel$moved || !ScreenFrame.moves()) return;
        ci.cancel();
        tfmadminpanel$moved = true;
        try {
            entity(state, ScreenFrame.realSize(scale), translation, rotation, camera,
                    ScreenFrame.realX(x0), ScreenFrame.realY(y0), ScreenFrame.realX(x1), ScreenFrame.realY(y1));
        } finally {
            tfmadminpanel$moved = false;
        }
    }
}
