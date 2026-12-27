package tfmadminpanel.mixin;

import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.NameSuggester;

import java.util.concurrent.CompletableFuture;

/** Leaves only what fits the argument in the suggestions for TotalFreedom's commands. */
@Mixin(CommandSuggestions.class)
public abstract class FittingSuggestionsMixin {
    @Shadow @Final private EditBox input;
    @Shadow private @Nullable CompletableFuture<Suggestions> pendingSuggestions;

    /** Right after the game has asked for suggestions to a command, and before it uses them. */
    @Inject(method = "updateCommandInfo", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/CommandSuggestions;pendingSuggestions:Ljava/util/concurrent/CompletableFuture;",
            opcode = Opcodes.PUTFIELD, ordinal = 0, shift = At.Shift.AFTER))
    private void tfm$onlyWhatFits(CallbackInfo ci) {
        if (pendingSuggestions == null) return;
        pendingSuggestions = NameSuggester.finish(input.getValue().substring(0, input.getCursorPosition()), pendingSuggestions);
    }
}
