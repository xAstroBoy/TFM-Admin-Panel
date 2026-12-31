package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ChatTranslator;
import tfmadminpanel.Confiscate;
import tfmadminpanel.SignBookViews;

/** Opens the kept copy when [View] of a spied sign or book is clicked in chat, and runs the panel's own buttons there. */
@Mixin(Screen.class)
public abstract class ScreenSpyClickMixin {
    @Inject(method = "defaultHandleGameClickEvent", at = @At("HEAD"), cancellable = true)
    private static void tfm$openSpied(ClickEvent event, Minecraft minecraft, @Nullable Screen activeScreen, CallbackInfo ci) {
        if (SignBookViews.click(event) || Confiscate.click(event) || ChatTranslator.click(event)) ci.cancel();
    }
}
