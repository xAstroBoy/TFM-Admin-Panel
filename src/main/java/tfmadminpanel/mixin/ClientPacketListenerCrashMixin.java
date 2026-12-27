package tfmadminpanel.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.CrashGuard;

/** Drops the packets of /crash and /rotate, see {@link CrashGuard}. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerCrashMixin {
    @Inject(method = "handleParticleEvent", at = @At("HEAD"), cancellable = true)
    private void tfm$guardParticles(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        if (CrashGuard.blocksParticles(packet)) ci.cancel();
    }

    @Inject(method = "handleMapItemData", at = @At("HEAD"), cancellable = true)
    private void tfm$guardMaps(ClientboundMapItemDataPacket packet, CallbackInfo ci) {
        if (CrashGuard.blocksMap(packet)) ci.cancel();
    }

    @Inject(method = "handleRespawn", at = @At("HEAD"), cancellable = true)
    private void tfm$guardRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        if (CrashGuard.blocksRespawn(packet)) ci.cancel();
    }

    @Inject(method = "handleRotatePlayer", at = @At("HEAD"), cancellable = true)
    private void tfm$guardRotation(ClientboundPlayerRotationPacket packet, CallbackInfo ci) {
        if (CrashGuard.blocksTurn()) ci.cancel();
    }

    @Inject(method = "handleLookAt", at = @At("HEAD"), cancellable = true)
    private void tfm$guardLookAt(ClientboundPlayerLookAtPacket packet, CallbackInfo ci) {
        if (CrashGuard.blocksTurn()) ci.cancel();
    }
}
