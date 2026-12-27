package tfmadminpanel.mixin;

import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.TextBombs;

/** Measures every translation as it is created, wherever it will be shown, see {@link TextBombs}. */
@Mixin(TranslatableContents.class)
public abstract class TranslatableContentsMixin implements TextBombs.Sized {
    @Shadow @Final private String key;
    @Shadow @Final private String fallback;
    @Shadow @Final private Object[] args;

    @Unique private long tfm$size;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void tfm$measure(CallbackInfo ci) {
        tfm$size = TextBombs.measure(key, fallback, args);
    }

    @Override
    public long tfm$size() {
        return tfm$size;
    }
}
