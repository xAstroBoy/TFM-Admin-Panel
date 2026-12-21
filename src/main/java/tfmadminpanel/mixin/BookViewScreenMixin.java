package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.PunishmentHistoryStore;
import tfmadminpanel.ui.PunishmentHudOverlay;

/**
 * Intercepts TotalFreedomMod 7.0.0-Volt's /ph Written Book GUI and replaces it
 * with our scrollable, CoreProtect-styled Punishment HUD overlay.
 */
@Mixin(BookViewScreen.class)
public abstract class BookViewScreenMixin {
    @Shadow
    private BookViewScreen.BookAccess bookAccess;

    @Inject(method = "init", at = @At("TAIL"))
    private void tfm$takeoverPhBook(CallbackInfo ci) {
        if (!AdminPresets.get().phBookTakeover) return;
        if (this.bookAccess == null || this.bookAccess.getPageCount() < 2) return;
        if (PunishmentHistoryStore.tryIngestBook(this.bookAccess.pages())) {
            PunishmentHudOverlay.requestExpand();
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> mc.gui.setScreen(new ChatScreen("", false)));
        }
    }
}
