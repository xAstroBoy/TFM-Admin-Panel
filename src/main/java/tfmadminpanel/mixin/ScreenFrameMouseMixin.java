package tfmadminpanel.mixin;

import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.ui.ScreenFrame;

/** Resized screens get the mouse where they think it is. */
@Mixin(MouseHandler.class)
public abstract class ScreenFrameMouseMixin {
    @Inject(method = {"getScaledXPos(Lcom/mojang/blaze3d/platform/Window;D)D", "getScaledYPos(Lcom/mojang/blaze3d/platform/Window;D)D"},
            at = @At("RETURN"), cancellable = true)
    private static void tfmadminpanel$distance(CallbackInfoReturnable<Double> cir) {
        tfmadminpanel$set(cir, ScreenFrame.distance(cir.getReturnValueD()));
    }

    // The game gets these from the two above, so they are scaled already.

    @Inject(method = "getScaledXPos(Lcom/mojang/blaze3d/platform/Window;)D", at = @At("RETURN"), cancellable = true)
    private void tfmadminpanel$mouseX(CallbackInfoReturnable<Double> cir) {
        tfmadminpanel$set(cir, ScreenFrame.mouseX(cir.getReturnValueD()));
    }

    @Inject(method = "getScaledYPos(Lcom/mojang/blaze3d/platform/Window;)D", at = @At("RETURN"), cancellable = true)
    private void tfmadminpanel$mouseY(CallbackInfoReturnable<Double> cir) {
        tfmadminpanel$set(cir, ScreenFrame.mouseY(cir.getReturnValueD()));
    }

    /** Setting a value ends the method, and then the same hooks of the other mods don't run. So only if it's another one. */
    @Unique
    private static void tfmadminpanel$set(CallbackInfoReturnable<Double> cir, double value) {
        if (value != cir.getReturnValueD()) cir.setReturnValue(value);
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void tfmadminpanel$button(long handle, MouseButtonInfo button, int action, CallbackInfo ci) {
        if (ScreenFrame.button(button.button(), action == 1)) ci.cancel();
    }
}
