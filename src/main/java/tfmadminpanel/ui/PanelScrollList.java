package tfmadminpanel.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonEvent;
import tfmadminpanel.compat.CompatRenderable;

import java.util.ArrayList;
import java.util.List;

/** Self-contained scrollable list for players, commands, and macros. */
public class PanelScrollList<T> extends CompatRenderable implements GuiEventListener {
    @FunctionalInterface
    public interface RowRenderer<T> {
        void render(GuiGraphicsExtractor g, T item, int index, int x, int y, int w, int h, boolean hovered);
    }

    @FunctionalInterface
    public interface RowClick<T> {
        void onClick(T item, int index, int localX);
    }

    private final int x, y, w, h, rowH;
    private final RowRenderer<T> renderer;
    private final RowClick<T> onClick;
    private List<T> entries = new ArrayList<>();
    private double scroll;
    private boolean focused;

    public PanelScrollList(int x, int y, int w, int h, int rowH, RowRenderer<T> renderer, RowClick<T> onClick) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.rowH = rowH;
        this.renderer = renderer;
        this.onClick = onClick;
    }

    public void setEntries(List<T> list) {
        this.entries = new ArrayList<>(list);
        clampScroll();
    }

    private double maxScroll() {
        return Math.max(0, entries.size() * rowH - h);
    }

    private void clampScroll() {
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    @Override
    protected void extract(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(x, y, x + w, y + h, 0xD814181B);
        g.outline(x, y, w, h, PanelButton.BORDER);
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        int start = Math.max(0, (int) (scroll / rowH));
        int end = Math.min(entries.size(), start + h / rowH + 2);
        int barW = maxScroll() > 0 ? 5 : 0;
        for (int i = start; i < end; i++) {
            int ry = y + i * rowH - (int) scroll;
            boolean hovered = mouseX >= x && mouseX < x + w - barW && mouseY >= Math.max(y, ry) && mouseY < Math.min(y + h, ry + rowH);
            renderer.render(g, entries.get(i), i, x + 1, ry, w - 2 - barW, rowH, hovered);
        }
        g.disableScissor();
        double max = maxScroll();
        if (max > 0) {
            int barH = Math.max(16, (int) ((h / (double) (entries.size() * rowH)) * h));
            int barY = y + (int) ((scroll / max) * (h - barH));
            g.fill(x + w - 4, barY, x + w - 1, barY + barH, PanelButton.ACCENT);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (mx < x || mx >= x + w || my < y || my >= y + h) return false;
        int idx = (int) ((my - y + scroll) / rowH);
        if (idx >= 0 && idx < entries.size()) {
            onClick.onClick(entries.get(idx), idx, (int) (mx - x));
            return true;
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
        scroll -= dy * rowH * 2;
        clampScroll();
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
