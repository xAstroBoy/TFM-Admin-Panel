package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenBookPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.RemoteSign;
import tfmadminpanel.SignBookViews;

/** Takes the server's answers to what {@link SignBookViews} and {@link RemoteSign} ask for. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerSpyMixin {
    /** The game calls these on the network thread first, and then again on its own. */
    @Unique
    private static boolean tfm$ready() {
        return Minecraft.getInstance().isSameThread();
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedBlock(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        if (tfm$ready() && SignBookViews.onBlockUpdate(packet)) ci.cancel();
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedText(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        if (tfm$ready() && SignBookViews.onBlockData(packet)) ci.cancel();
    }

    @Inject(method = "handleOpenSignEditor", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedSign(ClientboundOpenSignEditorPacket packet, CallbackInfo ci) {
        if (tfm$ready() && SignBookViews.onOpenSign(packet)) ci.cancel();
    }

    @Inject(method = "handleContainerSetSlot", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        if (tfm$ready() && SignBookViews.onSlot(packet)) ci.cancel();
    }

    @Inject(method = "handleSetPlayerInventory", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedInventory(ClientboundSetPlayerInventoryPacket packet, CallbackInfo ci) {
        if (tfm$ready() && SignBookViews.onInventory(packet)) ci.cancel();
    }

    @Inject(method = "handleContainerClose", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedClose(ClientboundContainerClosePacket packet, CallbackInfo ci) {
        if (tfm$ready() && SignBookViews.onClose(packet.getContainerId())) ci.cancel();
    }

    @Inject(method = "handleOpenBook", at = @At("HEAD"), cancellable = true)
    private void tfm$spiedBook(ClientboundOpenBookPacket packet, CallbackInfo ci) {
        if (tfm$ready() && Minecraft.getInstance().player != null
                && SignBookViews.onOpenBook(Minecraft.getInstance().player.getItemInHand(packet.hand()))) ci.cancel();
    }

    @Inject(method = "handleSystemChat", at = @At("HEAD"), cancellable = true)
    private void tfm$signAnswer(ClientboundSystemChatPacket packet, CallbackInfo ci) {
        if (!packet.overlay() && tfm$ready() && RemoteSign.onMessage(packet.content())) ci.cancel();
    }
}
