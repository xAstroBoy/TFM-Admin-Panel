package tfmadminpanel.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonEvent;
import tfmadminpanel.compat.CompatRenderable;

import java.util.ArrayList;
import java.util.List;

/** Scrollable list for players, commands and macros: striped rows in a sunken box, with a bar that can be dragged. */
public class PanelScrollList<T> extends CompatRenderable implements GuiEventListener {
    @FunctionalInterface
    public interface RowRenderer<T> {
        /** Draws what is in the row. The row itself, with its hover and selection, is already there. */
        void render(GuiGraphicsExtractor g, T item, int index, int x, int y, int w, int h, boolean hovered);
    }

    @FunctionalInterface
    public interface RowClick<T> {
        void onClick(T item, int index, int localX);
    }

    @FunctionalInterface
    public interface RowPick<T> {
        boolean picked(T item, int index);
    }

    private static final int BAR_W = 4;

    private final int x, y, w, h, rowH;
    private final RowRenderer<T> renderer;
    private final RowClick<T> onClick;
    private RowPick<T> picked = (item, index) -> false;
    private List<T> entries = new ArrayList<>();
    private double scroll;
    private boolean focused;
    private boolean barDrag;

    public PanelScrollList(int x, int y, int w, int h, int rowH, RowRenderer<T> renderer, RowClick<T> onClick) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.rowH = rowH;
        this.renderer = renderer;
        this.onClick = onClick;
    }

    /** Which rows are shown as chosen. */
    public PanelScrollList<T> picked(RowPick<T> picked) {
        this.picked = picked;
        return this;
    }

    public void setEntries(List<T> list) {
        this.entries = new ArrayList<>(list);
        clampScroll();
    }

    /** Height of the part that scrolls, inside the frame. */
    private int viewH() {
        return h - 2;
    }

    private double maxScroll() {
        return Math.max(0, entries.size() * rowH - viewH());
    }

    private void clampScroll() {
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private boolean overBar(double mx, double my) {
        return maxScroll() > 0 && mx >= x + w - BAR_W - 2 && mx < x + w && my >= y && my < y + h;
    }

    @Override
    protected void extract(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        BoxLook.well(g, x, y, w, h);
        double max = maxScroll();
        int barW = max > 0 ? BAR_W + 1 : 0;
        int top = y + 1;
        g.enableScissor(x + 1, top, x + w - 1, y + h - 1);
        int start = Math.max(0, (int) (scroll / rowH));
        int end = Math.min(entries.size(), start + viewH() / rowH + 2);
        for (int i = start; i < end; i++) {
            int ry = top + i * rowH - (int) scroll;
            boolean hovered = !barDrag && mouseX >= x + 1 && mouseX < x + w - 1 - barW
                    && mouseY >= Math.max(top, ry) && mouseY < Math.min(y + h - 1, ry + rowH);
            T entry = entries.get(i);
            BoxLook.row(g, x + 1, ry, w - 2 - barW, rowH, i, picked.picked(entry, i), hovered, PanelButton.ACCENT);
            renderer.render(g, entry, i, x + 1, ry, w - 2 - barW, rowH, hovered);
        }
        g.disableScissor();
        if (max > 0) {
            BoxLook.scrollbar(g, x + w - 1 - BAR_W, top, BAR_W, viewH(), viewH() / (double) (entries.size() * rowH), scroll, max,
                    barDrag || overBar(mouseX, mouseY) ? PanelButton.ACCENT_HOVER : PanelButton.ACCENT);
        }
    }

    /** Puts the middle of the bar under the mouse. */
    private void dragBarTo(double my) {
        int barH = BoxLook.thumb(viewH(), viewH() / (double) (entries.size() * rowH));
        if (viewH() <= barH) return;
        scroll = Math.clamp((my - y - 1 - barH / 2.0) / (viewH() - barH), 0.0, 1.0) * maxScroll();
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
        int idx = (int) Math.floor((my - y - 1 + scroll) / rowH);
        if (idx >= 0 && idx < entries.size()) {
            onClick.onClick(entries.get(idx), idx, (int) (mx - x));
            return true;
        }
        return false;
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
