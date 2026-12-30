package tfmadminpanel.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The shared look of the boxes beside chat: dark panels with Minecraft-style bevels.
 * CoreProtectGUI-Fork has a copy, so the boxes of both mods match.
 */
public final class BoxLook {
    public static final int TEXT = 0xFFF2F5FA;
    public static final int TEXT_DIM = 0xFFA9B4C4;
    public static final int TEXT_OFF = 0xFF6C7686;

    /** Button colours. */
    public static final int BASE = 0xFF3A424F;
    public static final int OFF = 0xFF20252D;
    public static final int RED = 0xFF7A2E37;
    public static final int RED_LIT = 0xFFB83A44;

    private static final int OUTLINE = 0xFF090B0F;
    private static final int SLOT = 0xFF12151B;

    private BoxLook() {
    }

    // ---------------------------------------------------------------- Scale

    /** Only there so a box can't vanish or grow without end. */
    private static final float MIN_SCALE = 0.05F;
    private static final float MAX_SCALE = 10.0F;
    /** Size that a shrunk box grows back to before dragging starts to widen it. */
    private static final float NORMAL = 0.85F;

    public static float limit(float wanted) {
        return Math.clamp(wanted, MIN_SCALE, MAX_SCALE);
    }

    /** The next step of 5%. Sizes that don't match whole screen pixels look a bit uneven. */
    public static float nextScale(float current, int delta) {
        double steps = limit(current) * 20.0;
        double next = delta > 0 ? Math.floor(steps + 0.001) + 1 : Math.ceil(steps - 0.001) - 1;
        return limit((float) (next / 20.0));
    }

    /** Size and scale of a box after a corner drag. */
    public record Resized(float scale, int w, int h) {
    }

    /**
     * Keeps the corner under the mouse: the box gets narrower or shorter down to what its layout needs,
     * and past that the whole box shrinks. dx and dy are screen distances since the drag started.
     * With useHeight off, the height neither shrinks the box nor needs to be saved.
     */
    public static Resized resize(float startScale, int startW, int startH, double dx, double dy, int minW, int minH, boolean useHeight) {
        boolean shrunk = startW <= minW || (useHeight && startH <= minH);
        float keep = shrunk ? Math.max(startScale, NORMAL) : startScale;
        double seenW = startW * startScale + dx;
        double seenH = startH * startScale + dy;
        float s = (float) Math.min(keep, seenW / minW);
        if (useHeight) s = (float) Math.min(s, seenH / minH);
        s = limit(s);
        return new Resized(s, Math.max(minW, (int) Math.round(seenW / s)), Math.max(minH, (int) Math.round(seenH / s)));
    }

    /** The text in lines that fit, those after the first moved in a little. */
    public static List<String> wrap(Font font, String s, int w) {
        List<String> out = new ArrayList<>();
        String line = "";
        for (String word : s.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (!line.isBlank() && font.width(longer) > w) {
                out.add(line);
                longer = "   " + word;
            }
            line = longer;
        }
        out.add(line);
        return out;
    }

    /** As much of a label as fits. No dots: on small buttons they would cost three letters. */
    public static String fit(Font font, String s, int w) {
        // The last letter's spacing may touch the edge.
        return font.plainSubstrByWidth(s, w - 1);
    }

    // ---------------------------------------------------------------- Shapes

    /** Filled box with its four corner pixels left out. */
    private static void cut(GuiGraphicsExtractor g, int x, int y, int w, int h, int col) {
        g.fill(x + 1, y, x + w - 1, y + 1, col);
        g.fill(x, y + 1, x + w, y + h - 1, col);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, col);
    }

    private static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x + 2, y + h, x + w + 1, y + h + 2, 0x48000000);
        g.fill(x + w, y + 2, x + w + 2, y + h, 0x48000000);
    }

    /** A box floating over the game: shadow, outline and a raised edge. */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int outline) {
        shadow(g, x, y, w, h);
        cut(g, x, y, w, h, outline == 0 ? OUTLINE : outline);
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF242A33, 0xFF181C23);
        bevel(g, x + 1, y + 1, w - 2, h - 2, 0x30FFFFFF, 0x50000000);
    }

    /** The draggable title bar of a panel, closed off by a line in the colour of the box. */
    public static void header(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, ItemStack icon, String title, int accent) {
        g.fillGradient(x + 2, y + 2, x + w - 2, y + h - 1, 0xFF39424F, 0xFF2A313B);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, accent);
        g.fakeItem(icon, x + 3, y + 1);
        g.text(font, title, x + 22, y + 5, TEXT);
    }

    private static void bevel(GuiGraphicsExtractor g, int x, int y, int w, int h, int light, int dark) {
        g.fill(x, y, x + w, y + 1, light);
        g.fill(x, y + 1, x + 1, y + h - 1, light);
        g.fill(x, y + h - 1, x + w, y + h, dark);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, dark);
    }

    /** Raised button. {@link #OFF} draws it flat, because there is nothing to click. */
    public static void button(GuiGraphicsExtractor g, int x, int y, int w, int h, int base, boolean hover) {
        if (base == OFF) {
            cut(g, x, y, w, h, OUTLINE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, OFF);
            return;
        }
        int col = hover ? mix(base, 0xFFFFFF, 0.16F) : base;
        cut(g, x, y, w, h, hover ? 0xFFE4EAF3 : OUTLINE);
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, mix(col, 0xFFFFFF, 0.08F), mix(col, 0, 0.12F));
        g.fill(x + 1, y + 1, x + w - 1, y + 2, mix(col, 0xFFFFFF, 0.28F));
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, mix(col, 0, 0.38F));
    }

    public static void button(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, int base, boolean hover) {
        button(g, x, y, w, h, base, hover);
        String text = fit(font, label, w);
        g.text(font, text, x + (w - font.width(text) + 1) / 2, y + (h - 8) / 2, base == OFF ? TEXT_OFF : TEXT);
    }

    /** Tab: the open one is raised and underlined, the others are only text until hovered. */
    public static void tab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean open, boolean hover, int accent, int textCol) {
        if (open) {
            button(g, x, y, w, h, BASE, false);
            g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, accent);
        } else {
            cut(g, x, y, w, h, hover ? 0x38FFFFFF : 0x30000000);
        }
        String text = fit(font, label, w);
        int col = textCol != 0 ? textCol : (open || hover ? TEXT : TEXT_DIM);
        g.text(font, text, x + (w - font.width(text) + 1) / 2, y + (h - 8) / 2, col);
    }

    /** Sunken box for typing in. */
    public static void field(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean focused, boolean hover, int accent) {
        cut(g, x, y, w, h, focused ? accent : (hover ? 0xFF8B97A8 : 0xFF4A5463));
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF0D1015);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF000000);
    }

    /** Carved line between two parts of a panel, two pixels tall. */
    public static void divider(GuiGraphicsExtractor g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, 0xFF0E1116);
        g.fill(x, y + 1, x + w, y + 2, 0x18FFFFFF);
    }

    /** The same line standing up, two pixels wide. */
    public static void dividerDown(GuiGraphicsExtractor g, int x, int y, int h) {
        g.fill(x, y, x + 1, y + h, 0xFF0E1116);
        g.fill(x + 1, y, x + 2, y + h, 0x18FFFFFF);
    }

    /** Sunken area that holds a list. */
    public static void well(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        cut(g, x, y, w, h, OUTLINE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF14171D);
    }

    /** One line of a list: striped, lighter under the mouse, and marked on the left when chosen. */
    public static void row(GuiGraphicsExtractor g, int x, int y, int w, int h, int index, boolean selected, boolean hover, int accent) {
        int col = selected ? mix(0xFF1C2028, accent, 0.24F) : (hover ? 0xFF343C48 : (index % 2 == 0 ? 0xFF1C2028 : 0xFF14171D));
        g.fill(x, y, x + w, y + h, col);
        if (selected) g.fill(x, y, x + 2, y + h, accent);
    }

    // ---------------------------------------------------------------- Small square

    /** The closed box: a raised frame around an inventory slot holding the icon. */
    public static void tile(GuiGraphicsExtractor g, int x, int y, int size, ItemStack icon, int accent, boolean hover, boolean alert) {
        shadow(g, x, y, size, size);
        cut(g, x, y, size, size, hover ? 0xFFE4EAF3 : (alert ? RED_LIT : OUTLINE));
        int frame = alert ? RED : BASE;
        if (hover) frame = mix(frame, 0xFFFFFF, 0.16F);
        g.fillGradient(x + 1, y + 1, x + size - 1, y + size - 1, mix(frame, 0xFFFFFF, 0.08F), mix(frame, 0, 0.18F));
        bevel(g, x + 1, y + 1, size - 2, size - 2, mix(frame, 0xFFFFFF, 0.28F), mix(frame, 0, 0.42F));
        int slot = (size - 18) / 2;
        g.fill(x + slot, y + slot, x + size - slot, y + size - slot, SLOT);
        bevel(g, x + slot, y + slot, 18, 18, 0xFF07090C, mix(frame, 0xFFFFFF, 0.20F));
        g.fill(x + slot, y + size - 3, x + size - slot, y + size - 2, accent);
        g.fakeItem(icon, x + (size - 16) / 2, y + (size - 16) / 2);
    }

    /** Count on the top right corner of a tile. */
    public static void badge(GuiGraphicsExtractor g, Font font, int x, int y, int size, String text, int col) {
        int w = Math.max(11, font.width(text) + 5);
        int bx = x + size - w + 3;
        int by = y - 2;
        cut(g, bx, by, w, 12, OUTLINE);
        g.fill(bx + 1, by + 1, bx + w - 1, by + 11, col);
        g.fill(bx + 1, by + 1, bx + w - 1, by + 2, mix(col, 0xFFFFFF, 0.3F));
        g.text(font, text, bx + (w - font.width(text) + 1) / 2, by + 2, 0xFFFFFFFF);
    }

    /** Small light on the top left corner of a tile: something is switched on. */
    public static void light(GuiGraphicsExtractor g, int x, int y, int col) {
        cut(g, x - 1, y - 1, 7, 7, OUTLINE);
        g.fill(x, y, x + 5, y + 5, col);
        g.fill(x, y, x + 5, y + 1, mix(col, 0xFFFFFF, 0.45F));
    }

    // ---------------------------------------------------------------- Bits

    /** Dots in the bottom right corner: drag here to resize. */
    public static void grip(GuiGraphicsExtractor g, int right, int bottom, int col) {
        for (int row = 0; row < 3; row++) {
            for (int c = 0; c <= row; c++) {
                int dx = right - 4 - c * 3;
                int dy = bottom - 10 + row * 3;
                g.fill(dx, dy, dx + 2, dy + 2, col);
            }
        }
    }

    /** Thin scrollbar; nothing is drawn when everything fits. */
    public static void scrollbar(GuiGraphicsExtractor g, int x, int y, int h, double shown, double offset, double maxOffset, int col) {
        scrollbar(g, x, y, 2, h, shown, offset, maxOffset, col);
    }

    /** Scrollbar of any width, for lists where it can be dragged. */
    public static void scrollbar(GuiGraphicsExtractor g, int x, int y, int w, int h, double shown, double offset, double maxOffset, int col) {
        if (maxOffset <= 0 || h <= 0) return;
        int barH = thumb(h, shown);
        int barY = y + (int) (Math.clamp(offset / maxOffset, 0.0, 1.0) * (h - barH));
        g.fill(x, y, x + w, y + h, 0xFF0D1015);
        g.fill(x, barY, x + w, barY + barH, col);
    }

    /** How tall the moving part of a scrollbar is. */
    public static int thumb(int h, double shown) {
        return Math.min(h, Math.max(12, (int) (h * shown)));
    }

    /** Blends the colour towards another one, keeping how see-through it is. */
    private static int mix(int col, int to, float t) {
        int r = Math.round(((col >> 16) & 0xFF) * (1 - t) + ((to >> 16) & 0xFF) * t);
        int gr = Math.round(((col >> 8) & 0xFF) * (1 - t) + ((to >> 8) & 0xFF) * t);
        int b = Math.round((col & 0xFF) * (1 - t) + (to & 0xFF) * t);
        return (col & 0xFF000000) | (r << 16) | (gr << 8) | b;
    }
}
