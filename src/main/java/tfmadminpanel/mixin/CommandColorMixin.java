package tfmadminpanel.mixin;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

/** A half-typed command or subcommand isn't a mistake yet, so it's grey. Red is kept for wrong input. */
@Mixin(CommandSuggestions.class)
public abstract class CommandColorMixin {
    @Inject(method = "formatText", at = @At("RETURN"), cancellable = true, require = 0)
    private static void tfm$greyWhileUnfinished(ParseResults<?> parse, String text, int offset,
                                                CallbackInfoReturnable<FormattedCharSequence> cir) {
        if (!tfm$unfinished(parse)) return;
        FormattedCharSequence original = cir.getReturnValue();
        cir.setReturnValue(sink -> original.accept((position, style, codePoint) -> {
            TextColor color = style.getColor();
            boolean red = color != null && color.getValue() == 0xFF5555;
            return sink.accept(position, red ? style.withColor(0xAAAAAA) : style, codePoint);
        }));
    }

    /** If the part that didn't parse is the start of a command or subcommand that fits there. */
    private static boolean tfm$unfinished(ParseResults<?> parse) {
        if (!parse.getReader().canRead()) return false;
        String rest = parse.getReader().getRemaining().stripLeading().toLowerCase(Locale.ROOT);
        if (rest.indexOf(' ') >= 0) return false;
        CommandContextBuilder<?> context = parse.getContext().getLastChild();
        CommandNode<?> node = context.getNodes().isEmpty()
                ? context.getRootNode()
                : context.getNodes().get(context.getNodes().size() - 1).getNode();
        if (node.getRedirect() != null) node = node.getRedirect();
        for (CommandNode<?> child : node.getChildren()) {
            if (child instanceof LiteralCommandNode<?> && child.getName().toLowerCase(Locale.ROOT).startsWith(rest)) return true;
        }
        return false;
    }
}
