package tfmadminpanel.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import tfmadminpanel.compat.CompatRenderable;

import java.util.List;

/**
 * Scrollable grid of crisp 20px-tall buttons so tabs with many actions never get squished.
 */
public class PanelButtonGrid extends CompatRenderable implements GuiEventListener {
    public record Item(String label, boolean selected, boolean danger, Runnable onClick) {
    }

    private final int x, y, w, h, cols;
    private final List<Item> items;
    private double scroll;
    private boolean focused;
    private boolean barDrag;

    private static final int BAR_W = 4;
    private static final int BTN_H = 20;
    private static final int GAP = 4;
    private static final int ROW_STEP = BTN_H + GAP;

    public PanelButtonGrid(int x, int y, int w, int h, int cols, List<Item> items) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = Math.max(24, h);
        this.cols = Math.max(1, cols);
        this.items = items;
    }

    private int totalContentH() {
        int rows = (items.size() + cols - 1) / cols;
        return Math.max(0, rows * ROW_STEP - GAP);
    }

    private double maxScroll() {
        return Math.max(0, totalContentH() - h);
    }

    @Override
    protected void extract(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        scroll = Math.clamp(scroll, 0, maxScroll());
        Font font = Minecraft.getInstance().font;
        boolean hasBar = maxScroll() > 0;
        int innerW = w - (hasBar ? 7 : 0);
        int cellW = (innerW - (cols - 1) * GAP) / cols;

        g.enableScissor(x, y, x + w, y + h);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            int col = i % cols;
            int row = i / cols;
            int bx = x + col * (cellW + GAP);
            int by = y + row * ROW_STEP - (int) scroll;
            if (by + BTN_H < y || by > y + h) continue;

            boolean hov = mouseX >= bx && mouseX < bx + cellW
                    && mouseY >= Math.max(y, by) && mouseY < Math.min(y + h, by + BTN_H);
            // Red for what needs a second click, amber while it waits for that click.
            int base = item.danger() ? (item.selected() ? BoxLook.RED_LIT : BoxLook.RED)
                    : (item.selected() ? PanelButton.LIT : BoxLook.BASE);
            BoxLook.button(g, font, bx, by, cellW, BTN_H, item.label(), base, hov);
            // A label that was cut short is shown in full on hover.
            if (hov && font.width(item.label()) > cellW - 1) {
                g.setTooltipForNextFrame(font, Component.literal(item.label()), mouseX, mouseY);
            }
        }
        g.disableScissor();

        if (hasBar) {
            BoxLook.scrollbar(g, x + w - BAR_W, y, BAR_W, h, h / (double) totalContentH(), scroll, maxScroll(),
                    barDrag || overBar(mouseX, mouseY) ? PanelButton.ACCENT_HOVER : PanelButton.ACCENT);
        }
    }

    private boolean overBar(double mx, double my) {
        return maxScroll() > 0 && mx >= x + w - BAR_W - 1 && mx < x + w && my >= y && my < y + h;
    }

    /** Puts the middle of the bar under the mouse. */
    private void dragBarTo(double my) {
        int barH = BoxLook.thumb(h, h / (double) totalContentH());
        if (h <= barH) return;
        scroll = Math.clamp((my - y - barH / 2.0) / (h - barH), 0.0, 1.0) * maxScroll();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!barDrag) return false;
        dragBarTo(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean was = barDrag;
        barDrag = false;
        return was;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (mx < x || mx >= x + w || my < y || my >= y + h) return false;
        if (overBar(mx, my)) {
            barDrag = true;
            dragBarTo(my);
            return true;
        }
        boolean hasBar = maxScroll() > 0;
        int innerW = w - (hasBar ? 7 : 0);
        int cellW = (innerW - (cols - 1) * GAP) / cols;

        for (int i = 0; i < items.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int bx = x + col * (cellW + GAP);
            int by = y + row * ROW_STEP - (int) scroll;
            if (mx >= bx && mx < bx + cellW && my >= Math.max(y, by) && my < Math.min(y + h, by + BTN_H)) {
                items.get(i).onClick().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isMouseOver(double mx, double my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (mx < x || mx >= x + w || my < y || my >= y + h) return false;
        if (maxScroll() <= 0) return false;
        scroll = Math.clamp(scroll - dy * ROW_STEP, 0, maxScroll());
        return true;
    }

    @Override
    public void setFocused(boolean focused) {
        this.focused = focused;
    }

    @Override
    public boolean isFocused() {
        return focused;
    }
}
