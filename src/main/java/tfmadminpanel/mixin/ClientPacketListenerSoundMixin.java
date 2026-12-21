package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ChatReactionSilencer;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerSoundMixin {
    @Inject(method = "handleSoundEvent", at = @At("HEAD"), cancellable = true)
    private void tfm$silenceChatReactionSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        if (packet == null || !Minecraft.getInstance().isSameThread()) return;
        if (ChatReactionSilencer.shouldBlockSound(
                packet.getSound(), packet.getSource(), packet.getX(), packet.getY(), packet.getZ(), true)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSoundEntityEvent", at = @At("HEAD"), cancellable = true)
    private void tfm$silenceChatReactionEntitySound(ClientboundSoundEntityPacket packet, CallbackInfo ci) {
        if (packet == null || !Minecraft.getInstance().isSameThread()) return;
        if (ChatReactionSilencer.shouldBlockSound(
                packet.getSound(), packet.getSource(), 0, 0, 0, false)) {
            ci.cancel();
        }
    }
}
