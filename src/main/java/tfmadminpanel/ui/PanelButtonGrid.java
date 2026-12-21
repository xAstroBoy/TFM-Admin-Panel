package tfmadminpanel.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonEvent;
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
            int bg = item.selected() ? PanelButton.SURFACE_SELECTED
                    : (hov ? PanelButton.SURFACE_HOVER : PanelButton.SURFACE);
            g.fill(bx, by, bx + cellW, by + BTN_H, bg);
            g.fill(bx + 1, by + 1, bx + cellW - 1, by + 2, 0x22FFFFFF);

            int accent = item.danger() ? PanelButton.DANGER : PanelButton.ACCENT;
            int border = (item.selected() || hov) ? accent : PanelButton.BORDER;
            g.outline(bx, by, cellW, BTN_H, border);
            if (item.selected() || hov) {
                g.fill(bx + 1, by + 2, bx + 3, by + BTN_H - 2, accent);
            }

            String text = PanelButton.ellipsize(font, item.label(), cellW - 8);
            int colTxt = hov ? (item.danger() ? 0xFFFF888D : PanelButton.ACCENT_HOVER)
                    : (item.selected() ? accent : PanelButton.TEXT_PRIMARY);
            g.text(font, text, bx + (cellW - font.width(text)) / 2, by + (BTN_H - 8) / 2, colTxt);
        }
        g.disableScissor();

        if (hasBar) {
            int barX = x + w - 4;
            g.fill(barX, y, barX + 3, y + h, 0x33FFFFFF);
            int contentH = totalContentH();
            int barH = Math.max(18, (int) ((h / (double) contentH) * h));
            int barY = y + (int) ((scroll / maxScroll()) * (h - barH));
            g.fill(barX, barY, barX + 3, barY + barH, PanelButton.ACCENT);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (mx < x || mx >= x + w || my < y || my >= y + h) return false;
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
