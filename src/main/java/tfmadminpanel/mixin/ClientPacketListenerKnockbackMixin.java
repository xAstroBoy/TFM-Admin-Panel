package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ExpelGuard;

/** Feeds the packets that can move the player to {@link ExpelGuard}. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerKnockbackMixin {
    @Unique
    private Vec3 tfm$movementBeforeExplosion;

    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"), cancellable = true)
    private void tfm$guardMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        if (ExpelGuard.shouldBlockMotion(packet.id(), packet.movement())) ci.cancel();
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void tfm$beforeExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        ExpelGuard.onExplosion(packet.center(), packet.radius());
        LocalPlayer player = Minecraft.getInstance().player;
        tfm$movementBeforeExplosion = player != null && ExpelGuard.blocksExplosions() ? player.getDeltaMovement() : null;
    }

    @Inject(method = "handleExplosion", at = @At("RETURN"))
    private void tfm$afterExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && tfm$movementBeforeExplosion != null) player.setDeltaMovement(tfm$movementBeforeExplosion);
        tfm$movementBeforeExplosion = null;
    }

    @Inject(method = "handlePlayerAbilities", at = @At("HEAD"))
    private void tfm$beforeAbilities(ClientboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        ExpelGuard.beforeAbilities(packet);
    }

    @Inject(method = "handlePlayerAbilities", at = @At("RETURN"))
    private void tfm$afterAbilities(ClientboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        ExpelGuard.afterAbilities();
    }

    @Inject(method = "handleSoundEvent", at = @At("HEAD"), cancellable = true)
    private void tfm$guardSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        if (ExpelGuard.shouldBlockSound(packet)) ci.cancel();
    }
}
