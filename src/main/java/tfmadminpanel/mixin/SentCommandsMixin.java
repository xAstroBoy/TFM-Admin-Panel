package tfmadminpanel.mixin;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.BanUndo;

/** Tells {@link BanUndo} about every command that really goes to the server, typed, clicked or sent by a mod. */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class SentCommandsMixin {
    @Inject(method = "send", at = @At("HEAD"))
    private void tfm$commandSent(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof ServerboundChatCommandPacket plain) BanUndo.sent(plain.command());
        else if (packet instanceof ServerboundChatCommandSignedPacket signed) BanUndo.sent(signed.command());
    }
}
