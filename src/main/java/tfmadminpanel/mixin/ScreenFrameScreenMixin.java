package tfmadminpanel.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ui.ScreenFrame;

/** Gives resized screens their size and draws them in their place. */
@Mixin(Screen.class)
public abstract class ScreenFrameScreenMixin {
    @ModifyVariable(method = {"init(II)V", "resize(II)V"}, at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int tfmadminpanel$width(int width) {
        return ScreenFrame.width((Screen) (Object) this, width);
    }

    @ModifyVariable(method = {"init(II)V", "resize(II)V"}, at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int tfmadminpanel$height(int height) {
        return ScreenFrame.height((Screen) (Object) this, height);
    }

    // These three change nothing. It's how to get the graphics in both 26.3 and 26.4, where the other arguments differ.

    @ModifyVariable(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("HEAD"), argsOnly = true)
    private GuiGraphicsExtractor tfmadminpanel$begin(GuiGraphicsExtractor graphics) {
        ScreenFrame.begin((Screen) (Object) this, graphics);
        return graphics;
    }

    @ModifyVariable(method = "extractRenderStateWithTooltipAndSubtitles", argsOnly = true,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;extractDeferredElements"))
    private GuiGraphicsExtractor tfmadminpanel$beforeTooltips(GuiGraphicsExtractor graphics) {
        ScreenFrame.beforeTooltips((Screen) (Object) this, graphics);
        return graphics;
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("RETURN"))
    private void tfmadminpanel$end(CallbackInfo ci) {
        ScreenFrame.end((Screen) (Object) this);
    }

    @Inject(method = "extractBlurredBackground", at = @At("HEAD"), cancellable = true)
    private void tfmadminpanel$noBlur(CallbackInfo ci) {
        if (ScreenFrame.noBlur((Screen) (Object) this)) ci.cancel();
    }
}
