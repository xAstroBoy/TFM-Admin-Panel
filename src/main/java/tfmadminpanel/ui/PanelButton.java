package tfmadminpanel.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import tfmadminpanel.compat.CompatButton;

/** Sleek dark-slate & warm-amber button with smooth hover transitions. */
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

    private final Runnable action;
    private Runnable rightClickAction;
    private boolean selected;
    private boolean danger;
    private float hoverAmount;
    private long lastFrameMs;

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
        boolean hovered = highlighted();
        long now = Util.getMillis();
        float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        float target = hovered && active ? 1f : 0f;
        hoverAmount += (target - hoverAmount) * Math.min(1f, dt * 14f);

        float t = Math.clamp(hoverAmount, 0f, 1f);
        int bg = lerpColor(selected ? SURFACE_SELECTED : SURFACE, SURFACE_HOVER, t);
        g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
        g.fill(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + 2, 0x22FFFFFF);

        int accent = danger ? DANGER : ACCENT;
        int accentHover = danger ? 0xFFFF888D : ACCENT_HOVER;
        int border = lerpColor(selected ? (danger ? DANGER : BORDER_STRONG) : BORDER, accentHover, t);
        g.outline(getX(), getY(), getWidth(), getHeight(), border);
        if (selected || t > 0.05f) {
            int a = (int) (Math.max(selected ? 1f : 0f, t) * 255) & 0xFF;
            g.fill(getX() + 1, getY() + 2, getX() + 3, getY() + getHeight() - 2, (a << 24) | (accent & 0x00FFFFFF));
        }

        Font font = Minecraft.getInstance().font;
        String label = ellipsize(font, getMessage().getString(), getWidth() - 6);
        int color = hovered ? accentHover : (selected ? accent : TEXT_PRIMARY);
        g.text(font, label, getX() + (getWidth() - font.width(label)) / 2, getY() + (getHeight() - 8) / 2, color);
    }

    public static String ellipsize(Font font, String s, int maxW) {
        if (maxW <= 4) return "";
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxW - font.width("..."))) + "...";
    }

    private static int lerpColor(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return ((int) Mth.lerp(t, aa, ba) << 24)
                | ((int) Mth.lerp(t, ar, br) << 16)
                | ((int) Mth.lerp(t, ag, bg) << 8)
                | (int) Mth.lerp(t, ab, bb);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
