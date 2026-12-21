package tfmadminpanel;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tfmadminpanel.compat.LoaderPlatform;
import tfmadminpanel.ui.AdminPanelScreen;
import tfmadminpanel.ui.ChatMacroOverlay;
import tfmadminpanel.ui.PanelButton;
import tfmadminpanel.ui.PunishmentHudOverlay;
import tfmadminpanel.ui.SignBookOverlay;

@Mod(TfmAdminPanel.MODID)
public final class TfmAdminPanel {
    public static final String MODID = "tfmadminpanel";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    private static KeyMapping openKey;

    public TfmAdminPanel() {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        initClient();
    }

    private static void initClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MODID, "main"));
        LoaderPlatform.init();
        AdminPresets.load();
        BanTimeFormatter.register();
        ChatCoordTp.register();
        CreativeKillCheck.register();
        IpLookupService.register();
        SignBookSpyStore.register();
        PunishmentHistoryStore.register();
        SmartPhLookup.register();
        IntelStore.register();
        ServerFeed.register();
        BotDetector.register();
        openKey = LoaderPlatform.registerKey(new KeyMapping("key.tfmadminpanel.open", InputConstants.KEY_P, category));

        LoaderPlatform.onScreenInit((mc, screen, w, h, addWidget) -> {
            if (screen instanceof PauseScreen) {
                addWidget.accept(PanelButton.of(4, 28, 90, 20,
                        Component.translatable("gui.tfmadminpanel.escape"),
                        () -> mc.gui.setScreen(new AdminPanelScreen(screen))));
            } else if (screen instanceof ChatScreen) {
                if (AdminPresets.get().overlayEnabled) {
                    ChatMacroOverlay overlay = new ChatMacroOverlay(screen, w, h);
                    addWidget.accept(overlay);
                    LoaderPlatform.onScreenScroll(screen, (s, mx, my, dx, dy) -> overlay.mouseScrolled(mx, my, dx, dy));
                }
                if (AdminPresets.get().signBookOverlayEnabled) {
                    SignBookOverlay sb = new SignBookOverlay(w, h);
                    addWidget.accept(sb);
                    LoaderPlatform.onScreenClick(screen, (s, ev) -> sb.mouseClicked(ev, false));
                    LoaderPlatform.onScreenRelease(screen, (s, ev) -> sb.mouseReleased(ev));
                    LoaderPlatform.onScreenScroll(screen, (s, mx, my, dx, dy) -> sb.mouseScrolled(mx, my, dx, dy));
                }
                if (AdminPresets.get().phHudEnabled) {
                    PunishmentHudOverlay ph = new PunishmentHudOverlay(w, h);
                    addWidget.accept(ph);
                    LoaderPlatform.onScreenClick(screen, (s, ev) -> ph.mouseClicked(ev, false));
                    LoaderPlatform.onScreenRelease(screen, (s, ev) -> ph.mouseReleased(ev));
                    LoaderPlatform.onScreenScroll(screen, (s, mx, my, dx, dy) -> ph.mouseScrolled(mx, my, dx, dy));
                }
            }
        });

        LoaderPlatform.onClientTick(mc -> {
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
