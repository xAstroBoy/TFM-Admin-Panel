package tfmadminpanel.toolkit;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The TF Admin Toolkit: tools that run commands and signs for the server. The items work with this mod alone; the creative
 * tab to take them from needs Infinity Item Editor, whose tabs have the search bar and the lines between sections.
 */
public final class Toolkit {
    private Toolkit() {
    }

    /** At launch, whether or not Infinity Item Editor is installed. */
    public static void register() {
        TfToolkit.allow();
        LoaderPlatform.onClientTick(SignWall::tick);
    }

    /** Infinity Item Editor calls this by name while it registers its own tabs. */
    public static void addTab() throws ReflectiveOperationException {
        Supplier<ItemStack> icon = () -> new ItemStack(Items.MACE);
        BiConsumer<BiConsumer<String, Integer>, Consumer<ItemStack>> contents = TfToolkit::add;
        Class.forName("infinityitemeditor.tabs.AddonTabs").getMethod("add", String.class, String.class, Supplier.class, BiConsumer.class)
                .invoke(null, "tf_admin_toolkit", "itemGroup.tfmadminpanel.toolkit", icon, contents);
    }

    /** What the tab does with signs that aren't a wall: text on both sides, only on the front, or only the signs without a wall of their own. */
    public static final List<String> SINGLE_SIGNS = List.of("both", "front", "hidden");

    private static Optional<CreativeModeTab> tab() {
        return BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(Identifier.fromNamespaceAndPath("infinityitemeditor", "tf_admin_toolkit"));
    }

    /** Whether Infinity Item Editor is there to show the tab. */
    public static boolean hasTab() {
        return tab().isPresent();
    }

    /** Switches to the next of {@link #SINGLE_SIGNS}. */
    public static void nextSingleSigns() {
        AdminPresets.Data data = AdminPresets.get();
        data.singleSigns = SINGLE_SIGNS.get((SINGLE_SIGNS.indexOf(data.singleSigns) + 1) % SINGLE_SIGNS.size());
        changed();
    }

    /** Shows or hides the shulker boxes with kits. */
    public static void toggleKits() {
        AdminPresets.get().toolkitKits = !AdminPresets.get().toolkitKits;
        changed();
    }

    /** Saves, and fills the tab again, as the game only does that when joining a world. */
    private static void changed() {
        AdminPresets.save();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        tab().ifPresent(tab -> tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                mc.level.enabledFeatures(), mc.options.operatorItemsTab().get(), mc.level.registryAccess())));
    }

    /** Text that starts with its formatting: {@code &#RRGGBB}, or {@code &} and a letter, one after the other. */
    static Component text(String coded) {
        Style style = Style.EMPTY;
        int i = 0;
        while (i + 1 < coded.length() && coded.charAt(i) == '&') {
            if (coded.charAt(i + 1) == '#') {
                style = style.withColor(Integer.parseInt(coded.substring(i + 2, i + 8), 16));
                i += 8;
            } else {
                ChatFormatting format = ChatFormatting.getByCode(coded.charAt(i + 1));
                if (format == null) break;
                style = format == ChatFormatting.BOLD ? style.withBold(true) : style.withColor(format);
                i += 2;
            }
        }
        return Component.literal(coded.substring(i)).withStyle(style);
    }

    static void name(ItemStack stack, String coded) {
        stack.set(DataComponents.CUSTOM_NAME, Component.empty().withStyle(style -> style.withItalic(false)).append(text(coded)));
    }
}
