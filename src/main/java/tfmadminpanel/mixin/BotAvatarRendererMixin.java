package tfmadminpanel.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.BotDetector;

@Mixin(AvatarRenderer.class)
public abstract class BotAvatarRendererMixin {
    @Inject(
            method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN")
    )
    private void tfm$addBotNameTag(Avatar entity, AvatarRenderState state, float tickDelta, CallbackInfo ci) {
        if (entity instanceof AbstractClientPlayer player && BotDetector.matches(player) && state.nameTag != null) {
            Component name = state.nameTag;
            MutableComponent tag = Component.literal("[BOT] ").withStyle(ChatFormatting.RED);
            state.nameTag = tag.append(name);
        }
    }
}
