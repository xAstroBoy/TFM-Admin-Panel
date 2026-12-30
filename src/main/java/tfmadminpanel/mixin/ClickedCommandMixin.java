package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ClickedCommands;

/** Leaves out the game's question before a clicked teleport or look-up, see {@link ClickedCommands}. */
@Mixin(ClientPacketListener.class)
public abstract class ClickedCommandMixin {
    @Inject(method = "sendUnattendedCommand", at = @At("HEAD"), cancellable = true)
    private void tfm$runAtOnce(String command, @Nullable Screen screen, CallbackInfo ci) {
        if (!ClickedCommands.runsAtOnce(command)) return;
        ((ClientPacketListener) (Object) this).send(new ServerboundChatCommandPacket(command.startsWith("/") ? command.substring(1) : command));
        Minecraft.getInstance().gui.setScreen(screen);
        ci.cancel();
    }
}
