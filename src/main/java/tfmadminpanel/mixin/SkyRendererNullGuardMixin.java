package tfmadminpanel.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.SkyRenderer;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents Cubism + CustomSkyboxes/Iris NullPointerException when sunriseAndSunsetColor is null.
 */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererNullGuardMixin {
    @Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true)
    private void tfm$guardNullSunriseColor(RenderPass pass, PoseStack poseStack, float angle, Vector4fc sunriseAndSunsetColor, CallbackInfo ci) {
        if (sunriseAndSunsetColor == null) {
            ci.cancel();
        }
    }
}
