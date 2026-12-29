package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.toolkit.SignWall;

/** Reads the server's messages as they arrive, as CoreProtectGUI takes CoreProtect's out before chat listeners see them. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerChatMixin {
    @Inject(method = "handleSystemChat", at = @At("HEAD"))
    private void tfm$readMessage(ClientboundSystemChatPacket packet, CallbackInfo ci) {
        // The game calls this on the network thread first, and then again on its own.
        if (!packet.overlay() && Minecraft.getInstance().isSameThread()) SignWall.onMessage(packet.content().getString());
    }
}
