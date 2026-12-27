package tfmadminpanel.mixin;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.NameSuggester;

import java.util.concurrent.CompletableFuture;

/** Where the client asks the server for suggestions. */
@Mixin(ClientSuggestionProvider.class)
public abstract class FastNameSuggestionsMixin {
    @Inject(method = "customSuggestion", at = @At("HEAD"), cancellable = true)
    private void tfm$useCached(CommandContext<?> context, CallbackInfoReturnable<CompletableFuture<Suggestions>> cir) {
        Suggestions cached = NameSuggester.cached(context.getInput());
        if (cached != null) cir.setReturnValue(CompletableFuture.completedFuture(cached));
    }

    @Inject(method = "customSuggestion", at = @At("RETURN"), cancellable = true)
    private void tfm$addNames(CommandContext<?> context, CallbackInfoReturnable<CompletableFuture<Suggestions>> cir) {
        cir.setReturnValue(NameSuggester.complete(context,cir.getReturnValue()));
    }
}
