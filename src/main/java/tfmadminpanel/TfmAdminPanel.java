package tfmadminpanel;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tfmadminpanel.ui.AdminPanelScreen;
import tfmadminpanel.ui.ChatMacroOverlay;
import tfmadminpanel.ui.PanelButton;

public final class TfmAdminPanel implements ClientModInitializer {
    public static final String MODID = "tfmadminpanel";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MODID, "main"));
    private static KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        AdminPresets.load();
        BanTimeFormatter.register();
        ChatCoordTp.register();
        PunishmentHistoryStore.register();
        SmartPhLookup.register();
        IntelStore.register();
        ServerFeed.register();
        BotDetector.register();
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tfmadminpanel.open", InputConstants.KEY_P, CATEGORY));

        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof PauseScreen) {
                Screens.getWidgets(screen).add(PanelButton.of(4, 28, 90, 20,
                        Component.translatable("gui.tfmadminpanel.escape"),
                        () -> mc.gui.setScreen(new AdminPanelScreen(screen))));
            } else if (screen instanceof ChatScreen && AdminPresets.get().overlayEnabled) {
                ChatMacroOverlay overlay = new ChatMacroOverlay(screen, w, h);
                Screens.getWidgets(screen).add(overlay);
                ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, dx, dy) -> !overlay.mouseScrolled(mx, my, dx, dy));
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null) {
                while (openKey.consumeClick()) ;
                return;
            }
            AdminPresets.tick(mc);
            while (openKey.consumeClick()) {
                if (mc.gui.screen() == null) {
                    mc.gui.setScreen(new AdminPanelScreen(null));
                }
            }
        });
    }
}
