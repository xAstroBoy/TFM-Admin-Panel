package tfmadminpanel.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.ChatMenu;
import tfmadminpanel.ChatMenuActions;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Puts the rows of {@link ChatMenu} into ChatPatches' right-click menu of a chat line. */
@Pseudo
@Mixin(targets = "obro1961.chatpatches.gui.ContextMenu", remap = false)
public abstract class ChatPatchesContextMenuMixin {
    @Shadow(remap = false)
    @Final
    private GameProfile messageSender;

    @Shadow(remap = false)
    @Final
    private GuiMessage selectedLine;

    @Shadow(remap = false)
    private void registerProxyButton(Component name, Component defaultChild, Object icon) {
    }

    @Shadow(remap = false)
    private void registerButton(Component name, int column, Object icon, Supplier<Component> hover, Button.OnPress onPress) {
    }

    @Inject(
            method = "init(Ljava/util/function/Consumer;)V",
            at = @At(value = "INVOKE", target = "Lobro1961/chatpatches/gui/ContextMenu$Grid;updateButtonMetadata()V", remap = false),
            remap = false
    )
    private void tfm$addContextMenuActions(Consumer<AbstractButton> adder, CallbackInfo ci) {
        if (selectedLine == null || selectedLine.content() == null) return;
        String sender = messageSender == null || messageSender.name() == null ? "" : messageSender.name();
        // The menu's own Reply row is only there for a line with a sender.
        ChatMenuActions actions = new ChatMenuActions(selectedLine.content(), sender, !sender.isBlank());
        ChatMenu.Menu menu = actions.menu();

        // Newer versions take our copies into their own Copy row. Older ones get a row for them.
        if (!menu.copy().isEmpty() && !tfm$place("addTo")) {
            registerButton(ChatMenuActions.label("Copy more", ChatMenu.Tone.PLAIN), 0, actions.icon("feather"), null, button -> {
            });
        }
        menu.copy().forEach(entry -> tfm$add(actions, entry));

        tfm$place("addBelow");
        for (ChatMenu.Row row : menu.rows()) {
            if (row.divider()) tfm$call("divider");
            Component label = ChatMenuActions.label(row.label(), row.tone());
            ChatMenu.Entry clicked = row.entries().stream().filter(entry -> entry.action().equals(row.click())).findFirst().orElse(null);
            if (clicked != null) {
                // The menu underlines the entry that a click on the row goes to.
                registerProxyButton(label, ChatMenuActions.label(clicked.label(), clicked.tone()), actions.icon(row.icon()));
            } else {
                registerButton(label, 0, actions.icon(row.icon()),
                        ChatMenuActions.tooltip(row.click(), row.entries().isEmpty() ? row.hover() : null), button -> actions.press(row.click()));
            }
            row.entries().forEach(entry -> tfm$add(actions, entry));
        }
    }

    @Unique
    private void tfm$add(ChatMenuActions actions, ChatMenu.Entry entry) {
        if (entry.divider()) tfm$call("divider");
        registerButton(ChatMenuActions.label(entry.label(), entry.tone()), 1, actions.icon(entry.icon()),
                ChatMenuActions.tooltip(entry.action(), entry.hover()), button -> actions.press(entry.action()));
    }

    /** Asks the menu to put what comes next into or below its Copy row. False if it's a version that can't. */
    @Unique
    private boolean tfm$place(String method) {
        try {
            return (boolean) getClass().getMethod(method, String.class).invoke(this, "copy");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Calls a method of the menu that older versions don't have. */
    @Unique
    private void tfm$call(String method) {
        try {
            getClass().getMethod(method).invoke(this);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Without it the rows only lose their dividing lines.
        }
    }
}
