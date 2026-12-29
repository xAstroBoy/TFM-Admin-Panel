package tfmadminpanel.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.CompatButton;

/** Button, toggle or tab in the look of the boxes. Amber when chosen, red when dangerous. */
public class PanelButton extends CompatButton {
    public static final int TEXT_PRIMARY = 0xFFF4F5EF;
    public static final int TEXT_MUTED = 0xFF939B93;
    public static final int ACCENT = 0xFFFFB347;
    public static final int ACCENT_HOVER = 0xFFFFD073;
    public static final int DANGER = 0xFFFF5F66;
    public static final int SURFACE = 0xE11D2428;
    public static final int SURFACE_HOVER = 0xF13B4546;
    public static final int SURFACE_SELECTED = 0xF12D3435;
    public static final int BORDER = 0x7C68706A;
    public static final int BORDER_STRONG = 0xD7FFB347;

    /** Button that is chosen, or a toggle that is on. */
    public static final int LIT = 0xFF8F6222;

    private final Runnable action;
    private Runnable rightClickAction;
    private boolean selected;
    private boolean danger;
    private boolean tab;
    private ItemStack icon;
    private boolean hasTooltip;

    public PanelButton(int x, int y, int w, int h, Component text, Runnable action) {
        super(x, y, w, h, text);
        this.action = action;
    }

    public static PanelButton of(int x, int y, int w, int h, Component text, Runnable action) {
        return new PanelButton(x, y, w, h, text, action);
    }

    public PanelButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public PanelButton danger(boolean danger) {
        this.danger = danger;
        return this;
    }

    public PanelButton onRightClick(Runnable rightClickAction) {
        this.rightClickAction = rightClickAction;
        return this;
    }

    /** Draws it as a tab: only the chosen one is raised. */
    public PanelButton tab() {
        this.tab = true;
        return this;
    }

    /** Item shown before the label, or instead of it when the label doesn't fit. */
    public PanelButton icon(ItemStack icon) {
        this.icon = icon;
        return this;
    }

    @Override
    public void setTooltip(@Nullable Tooltip tooltip) {
        hasTooltip = tooltip != null;
        super.setTooltip(tooltip);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT && rightClickAction != null && active && visible
                && event.x() >= getX() && event.x() < getX() + getWidth()
                && event.y() >= getY() && event.y() < getY() + getHeight()) {
            rightClickAction.run();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onPress(InputWithModifiers input) {
        if (action != null) action.run();
    }

    @Override
    protected void extractButton(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        boolean hovered = highlighted() && active;
        Font font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        String label = getMessage().getString();
        int accent = danger ? 0xFFE05260 : ACCENT;
        boolean cut;
        if (icon != null) {
            // The label goes beside the icon only when all of it fits.
            int textW = font.width(label);
            boolean named = w >= 16 + 3 + textW + 8;
            int left = x + (w - (named ? 16 + 3 + textW : 16)) / 2;
            if (tab) BoxLook.tab(g, font, x, y, w, h, "", selected, hovered, accent, 0);
            else BoxLook.button(g, x, y, w, h, base(), hovered);
            g.fakeItem(icon, left, y + (h - 16) / 2 - (tab ? 1 : 0));
            if (named) g.text(font, label, left + 19, y + (h - 8) / 2, !tab || selected || hovered ? BoxLook.TEXT : BoxLook.TEXT_DIM);
            cut = !named;
        } else {
            if (tab) BoxLook.tab(g, font, x, y, w, h, label, selected, hovered, accent, 0);
            else BoxLook.button(g, font, x, y, w, h, label, base(), hovered);
            cut = font.width(label) > w - 1;
        }
        // A label that was cut short is shown in full on hover.
        if (cut && !hasTooltip && isHovered()) g.setTooltipForNextFrame(font, getMessage(), mouseX, mouseY);
    }

    private int base() {
        if (!active) return BoxLook.OFF;
        if (danger) return selected ? BoxLook.RED_LIT : BoxLook.RED;
        return selected ? LIT : BoxLook.BASE;
    }

    public static String ellipsize(Font font, String s, int maxW) {
        if (maxW <= 4) return "";
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxW - font.width("..."))) + "...";
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
