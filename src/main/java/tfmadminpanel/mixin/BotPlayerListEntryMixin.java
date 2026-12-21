package tfmadminpanel.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.BotDetector;

@Mixin(PlayerInfo.class)
public abstract class BotPlayerListEntryMixin {
    @Inject(method = "getTabListDisplayName", at = @At("RETURN"), cancellable = true)
    private void tfm$addBotTabTag(CallbackInfoReturnable<Component> cir) {
        PlayerInfo entry = (PlayerInfo) (Object) this;
        if (BotDetector.matches(entry)) {
            Component name = cir.getReturnValue();
            MutableComponent tag = Component.literal("[BOT] ").withStyle(ChatFormatting.RED);
            if (name == null) {
                String raw = entry.getProfile() != null && entry.getProfile().name() != null ? entry.getProfile().name() : "";
                cir.setReturnValue(tag.append(Component.literal(raw)));
            } else {
                cir.setReturnValue(tag.append(name));
            }
        }
    }
}
