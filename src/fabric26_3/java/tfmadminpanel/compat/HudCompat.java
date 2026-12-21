package tfmadminpanel.compat;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

/** HUD render hook; the loader API differs between Minecraft 26.3 and 26.4. */
final class HudCompat {
    private HudCompat() {}

    static void register(Consumer<GuiGraphicsExtractor> cb) {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("tfmadminpanel", "pinned_hud"),
                (g, delta) -> cb.accept(g));
    }
}
