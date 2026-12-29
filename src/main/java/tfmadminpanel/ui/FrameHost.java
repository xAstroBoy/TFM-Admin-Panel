package tfmadminpanel.ui;

import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.TfmAdminPanel;
import tfmadminpanel.compat.CompatScreen;
import tfmadminpanel.compat.LoaderPlatform;

import java.nio.file.Path;

/** Which screens {@link ScreenFrame} can resize. */
final class FrameHost {
    private FrameHost() {
    }

    static boolean owns(Screen screen) {
        return screen instanceof CompatScreen;
    }

    /** The size of a box in the middle that is all there is to a screen, or null if the screen uses all its room. */
    static int @Nullable [] panel(Screen screen) {
        return screen instanceof SignScreen ? new int[]{SignScreen.W, SignScreen.H} : null;
    }

    /** What the size of such a box is saved under. */
    static String name(Screen screen) {
        return "sign";
    }

    static Path file() {
        return LoaderPlatform.configDir().resolve(TfmAdminPanel.MODID).resolve("windows.properties");
    }
}
