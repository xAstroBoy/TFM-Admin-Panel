package tfmadminpanel.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.neoforge.client.event.RenderHudEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.function.Consumer;

/** HUD render hook; the loader API differs between Minecraft 26.3 and 26.4. */
final class HudCompat {
    private HudCompat() {}

    static void register(Consumer<GuiGraphicsExtractor> cb) {
        NeoForge.EVENT_BUS.addListener((RenderHudEvent.Post e) -> cb.accept(e.getGuiGraphics()));
    }
}
