package tfmadminpanel.mixin;

import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.NameSuggester;

/** With "Suggestions: ON TAB", the list in chat opens when Tab is pressed and not while typing. */
@Mixin(CommandSuggestions.class)
public abstract class SuggestionsOnTabMixin {
    @Shadow @Final private Screen screen;
    @Shadow @Final private EditBox input;

    @Shadow public abstract boolean isVisible();

    @Redirect(method = "updateUsageInfo", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/CommandSuggestions;showSuggestions(Z)V"))
    private void tfm$waitForTab(CommandSuggestions self, boolean immediateNarration) {
        if (!tfm$onTab() || NameSuggester.takeTab(tfm$typed())) self.showSuggestions(immediateNarration);
    }

    @Inject(method = "keyPressed", at = @At("RETURN"))
    private void tfm$rememberTab(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (tfm$onTab() && event.isCycleFocus() && !isVisible()) NameSuggester.tabPressed(tfm$typed());
    }

    private boolean tfm$onTab() {
        return screen instanceof ChatScreen && AdminPresets.get().suggestionsOnTab;
    }

    private String tfm$typed() {
        return input.getValue().substring(0, input.getCursorPosition());
    }
}
