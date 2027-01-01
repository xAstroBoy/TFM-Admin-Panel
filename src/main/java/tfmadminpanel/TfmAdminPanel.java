package tfmadminpanel;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tfmadminpanel.compat.CompatWidget;
import tfmadminpanel.compat.LoaderPlatform;
import tfmadminpanel.toolkit.Toolkit;
import tfmadminpanel.ui.AdminPanelScreen;
import tfmadminpanel.ui.ChatMacroOverlay;
import tfmadminpanel.ui.CmdSpyOverlay;
import tfmadminpanel.ui.OverlayStack;
import tfmadminpanel.ui.PanelButton;
import tfmadminpanel.ui.PunishmentHudOverlay;
import tfmadminpanel.ui.SignBookOverlay;

import java.util.ArrayList;
import java.util.List;

public final class TfmAdminPanel implements ClientModInitializer {
    public static final String MODID = "tfmadminpanel";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MODID, "main"));
    private static KeyMapping openKey;
    private static KeyMapping vanishKey;
    private static KeyMapping guardKey;
    private static KeyMapping bindsKey;

    @Override
    public void onInitializeClient() {
        initClient();
    }

    public static void initClient() {
        AdminPresets.load();
        BanTimeFormatter.register();
        // Before those that add buttons, so it reads the line as it was written.
        ChatTranslator.register();
        ChatCoordTp.register();
        ChatReactionSilencer.register();
        CreativeKillCheck.register();
        IpLookupService.register();
        SignBookSpyStore.register();
        CmdSpyStore.register();
        JoinNames.register();
        PunishmentHistoryStore.register();
        PunishmentLog.register();
        SmartPhLookup.register();
        IntelStore.register();
        ServerFeed.register();
        BotDetector.register();
        InappBuildDetector.register();
        BanHammerHandler.register();
        Confiscate.register();
        CoinGrab.register();
        ReportCleaner.register();
        Toolkit.register();
        openKey = LoaderPlatform.registerKey(new KeyMapping("key.tfmadminpanel.open", InputConstants.KEY_P, CATEGORY));
        vanishKey = LoaderPlatform.registerKey(new KeyMapping("key.tfmadminpanel.vanish", InputConstants.UNKNOWN.getValue(), CATEGORY));
        bindsKey = LoaderPlatform.registerKey(new KeyMapping("key.tfmadminpanel.binds", InputConstants.UNKNOWN.getValue(), CATEGORY));
        guardKey = LoaderPlatform.registerKey(new KeyMapping("key.tfmadminpanel.kbguard", InputConstants.UNKNOWN.getValue(), CATEGORY));

        LoaderPlatform.onHudRender(g -> {
            SignBookOverlay.renderPinned(g);
            CmdSpyOverlay.renderPinned(g);
        });

        LoaderPlatform.onScreenInit((mc, screen, w, h, addWidget) -> {
            if (screen instanceof PauseScreen) {
                addWidget.accept(PanelButton.of(4, 28, 90, 20,
                        Component.translatable("gui.tfmadminpanel.escape"),
                        () -> mc.gui.setScreen(new AdminPanelScreen(screen))));
            } else if (screen instanceof ChatScreen) {
                List<CompatWidget> overlays = new ArrayList<>();
                if (AdminPresets.get().overlayEnabled) {
                    ChatMacroOverlay overlay = new ChatMacroOverlay(screen, w, h);
                    addWidget.accept(overlay);
                    overlays.add(overlay);
                }
                if (AdminPresets.get().signBookOverlayEnabled) {
                    SignBookOverlay sb = new SignBookOverlay(w, h);
                    addWidget.accept(sb);
                    overlays.add(sb);
                }
                if (AdminPresets.get().phHudEnabled) {
                    PunishmentHudOverlay ph = new PunishmentHudOverlay(w, h);
                    addWidget.accept(ph);
                    overlays.add(ph);
                }
                if (AdminPresets.get().cmdSpyOverlayEnabled) {
                    CmdSpyOverlay cs = new CmdSpyOverlay(w, h);
                    addWidget.accept(cs);
                    overlays.add(cs);
                }
                if (!overlays.isEmpty()) {
                    OverlayStack.attach(screen, overlays);
                }
            }
        });

        LoaderPlatform.onClientTick(mc -> {
            if (mc.player == null) {
                while (openKey.consumeClick()) ;
                while (vanishKey.consumeClick()) ;
                while (guardKey.consumeClick()) ;
                return;
            }
            AdminPresets.tick(mc);
            while (guardKey.consumeClick()) ExpelGuard.cycle();
            while (bindsKey.consumeClick()) {
                if (mc.gui.screen() == null) mc.gui.setScreen(new tfmadminpanel.ui.ItemBindScreen(null));
            }
            while (openKey.consumeClick()) {
                if (mc.gui.screen() == null) {
                    mc.gui.setScreen(new AdminPanelScreen(null));
                }
            }
            while (vanishKey.consumeClick()) {
                if (mc.getConnection() != null) {
                    mc.getConnection().sendCommand("vanish");
                }
            }
        });
    }
}
