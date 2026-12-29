package tfmadminpanel.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.network.chat.Component;
import org.joml.Vector2i;
import org.joml.Vector2ic;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Makes this mod's screens any size: drag the dots in the bottom right corner. A smaller screen is a window over the game,
 * with a bar on top to move it. The screens themselves only see a smaller width and height, and past the smallest size
 * their layout can take, everything in them shrinks.
 * The author's other mods have a copy of this and of the ScreenFrame mixins; only FrameHost differs.
 */
public final class ScreenFrame {
    /** The smallest size the game promises its screens. */
    private static final int MIN_W = 320, MIN_H = 240;
    private static final int BAR = 10, GRIP = 11, ICON = 11;
    /** Screen pixels a window never gets smaller than, so it can still be caught. */
    private static final int LEAST_W = 48, LEAST_H = 36;
    private static final double LEAST_SCALE = 0.1;

    /** Where a screen is drawn: its corner and scale in the game's GUI pixels, and the size it thinks it has. */
    private record Place(double x, double y, double scale, int w, int h, boolean window) {
    }

    private enum Drag {MOVE, RESIZE, SCALE}

    /** The window all normal screens open in, without its bar. Not used while full. */
    private static double winX, winY, winW, winH;
    private static boolean full = true;
    private static final Properties SAVED = new Properties();
    private static boolean loaded;

    private static @Nullable Drag drag;
    private static @Nullable Screen dragged;
    /** From the mouse to what it holds, and where the mouse was pressed. */
    private static double grabX, grabY, pressX, pressY;
    private static boolean moved;
    private static long lastBarClick;

    /** The screen being drawn, its place, and if the drawing is moved there right now. */
    private static @Nullable Screen drawing;
    private static @Nullable Place at;
    private static boolean pushed;

    private ScreenFrame() {
    }

    // ---------------------------------------------------------------- where screens are

    private static int realW() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int realH() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    /** On the title screen everything stays full, as there is no game to see behind it. */
    private static boolean handles(@Nullable Screen screen) {
        return screen != null && Minecraft.getInstance().level != null && FrameHost.owns(screen);
    }

    /** Null while a screen has its normal size and place. */
    private static @Nullable Place place(@Nullable Screen screen) {
        if (!handles(screen)) return null;
        load();
        int realW = realW(), realH = realH();
        int[] panel = FrameHost.panel(screen);
        if (panel != null) {
            double scale = panelScale(screen, panel);
            if (scale == 1) return null;
            int w = (int) Math.ceil(realW / scale), h = (int) Math.ceil(realH / scale);
            return new Place((realW - w * scale) / 2, (realH - h * scale) / 2, scale, w, h, false);
        }
        if (full) return null;
        double shownW = Math.clamp(winW, LEAST_W, Math.max(LEAST_W, realW));
        double shownH = Math.clamp(winH, LEAST_H, Math.max(LEAST_H, realH - BAR));
        int minW = Math.min(MIN_W, realW), minH = Math.min(MIN_H, realH);
        double scale = Math.min(1, Math.min(shownW / minW, shownH / minH));
        int w = Math.max(minW, (int) (shownW / scale)), h = Math.max(minH, (int) (shownH / scale));
        double x = Math.clamp(winX, 0, Math.max(0, realW - w * scale));
        double y = Math.clamp(winY, BAR, Math.max(BAR, realH - h * scale));
        // Whole pixels, so text stays sharp at full scale.
        return new Place(Math.round(x), Math.round(y), scale, w, h, true);
    }

    /** How big a box of one fixed size in the middle of the screen is drawn. It never gets bigger than fits. */
    private static double panelScale(Screen screen, int[] panel) {
        double wanted;
        try {
            wanted = Double.parseDouble(SAVED.getProperty("scale." + FrameHost.name(screen), "1"));
        } catch (NumberFormatException e) {
            wanted = 1;
        }
        return limitScale(wanted, panel);
    }

    private static double limitScale(double wanted, int[] panel) {
        double fits = Math.max(1, Math.min((double) realW() / (panel[0] + 8), (double) realH() / (panel[1] + 8)));
        double scale = Math.clamp(wanted, LEAST_SCALE, fits);
        return Math.abs(scale - 1) < 0.02 ? 1 : scale;
    }

    // ---------------------------------------------------------------- what the screen sees (called by the mixins)

    /** The width a screen gets when the game sets its size. */
    public static int width(Screen screen, int width) {
        Place place = place(screen);
        return place == null ? width : place.w;
    }

    public static int height(Screen screen, int height) {
        Place place = place(screen);
        return place == null ? height : place.h;
    }

    /** A distance the mouse moved, as the open screen sees it. */
    public static double distance(double value) {
        Place place = place(Minecraft.getInstance().gui.screen());
        return place == null ? value : value / place.scale;
    }

    /** The mouse's position, already divided by the scale through {@link #distance}. */
    public static double mouseX(double value) {
        Place place = place(Minecraft.getInstance().gui.screen());
        return place == null ? value : value - place.x / place.scale;
    }

    public static double mouseY(double value) {
        Place place = place(Minecraft.getInstance().gui.screen());
        return place == null ? value : value - place.y / place.scale;
    }

    /** The world isn't blurred behind a window. */
    public static boolean noBlur(Screen screen) {
        return screen == drawing && at != null && at.window;
    }

    // ---------------------------------------------------------------- drawing

    /** Before a screen draws anything. */
    public static void begin(Screen screen, GuiGraphicsExtractor g) {
        if (screen != Minecraft.getInstance().gui.screen()) return;
        drawing = null;
        at = null;
        pushed = false;
        if (!handles(screen)) return;
        follow(screen);
        drawing = screen;
        at = place(screen);
        if (at == null) return;
        if (at.window) {
            int x = (int) at.x, y = (int) at.y, right = (int) Math.ceil(at.x + at.w * at.scale), bottom = (int) Math.ceil(at.y + at.h * at.scale);
            boolean bar = drag == Drag.MOVE || onBar(at, rawX(), rawY());
            g.fill(x - 1, y - BAR, right + 1, bottom + 1, 0xFF090B0F);
            g.fillGradient(x, y - BAR + 1, right, y - 1, bar ? 0xFF4B5666 : 0xFF39424F, bar ? 0xFF39424F : 0xFF2A313B);
            for (int i = -2; i <= 2; i++) g.fill((x + right) / 2 + i * 5, y - BAR + 4, (x + right) / 2 + i * 5 + 2, y - BAR + 6, 0xFFA9B4C4);
            boolean icon = bar && drag == null && rawX() >= right - ICON;
            g.outline(right - ICON + 2, y - BAR + 2, 7, 6, icon ? 0xFFFFFFFF : 0xFFA9B4C4);
            g.fill(right - ICON + 2, y - BAR + 2, right - ICON + 9, y - BAR + 4, icon ? 0xFFFFFFFF : 0xFFA9B4C4);
            g.fill(x, y, right, bottom, 0xD8101318);
        }
        g.pose().pushMatrix();
        g.pose().translate((float) at.x, (float) at.y);
        g.pose().scale((float) at.scale, (float) at.scale);
        if (at.window) g.enableScissor(0, 0, at.w, at.h);
        pushed = true;
    }

    /** After the screen itself and before its tooltips, which stay full size. */
    public static void beforeTooltips(Screen screen, GuiGraphicsExtractor g) {
        if (screen != drawing) return;
        if (pushed) {
            if (at.window) g.disableScissor();
            g.pose().popMatrix();
            pushed = false;
        }
        double[] corner = corner(screen, at);
        boolean lit = drag == Drag.RESIZE || drag == Drag.SCALE || drag == null && onGrip(corner, rawX(), rawY());
        int right = (int) corner[0], bottom = (int) corner[1];
        g.nextStratum();
        for (int row = 0; row < 3; row++) {
            for (int c = 0; c <= row; c++) {
                int x = right - 3 - c * 3, y = bottom - 9 + row * 3;
                g.fill(x, y, x + 3, y + 3, 0xA0000000);
                g.fill(x, y, x + 2, y + 2, lit ? 0xFFFFFFFF : 0xFF8B97A8);
            }
        }
        if (drag != null) return;
        String hint = lit ? "Drag to resize" : at != null && at.window && onBar(at, rawX(), rawY())
                ? rawX() >= at.x + at.w * at.scale - ICON ? "Full size" : "Drag to move" : null;
        if (hint == null) return;
        double scale = at == null ? 1 : at.scale;
        g.setTooltipForNextFrame(Minecraft.getInstance().font, Component.literal(hint),
                (int) ((rawX() - (at == null ? 0 : at.x)) / scale), (int) ((rawY() - (at == null ? 0 : at.y)) / scale));
    }

    /** After everything, tooltips included. */
    public static void end(Screen screen) {
        if (screen != drawing) return;
        drawing = null;
        at = null;
    }

    // ---------------------------------------------------------------- things the game draws without looking at the scale

    /** If positions have to be turned into real ones by hand. */
    public static boolean moves() {
        return pushed;
    }

    /** The width there is to draw in, or the given one of the whole game when no resized screen is being drawn. */
    public static int room(int width) {
        return pushed ? at.w : width;
    }

    public static int roomDown(int height) {
        return pushed ? at.h : height;
    }

    public static int realX(int x) {
        return pushed ? (int) Math.round(at.x + x * at.scale) : x;
    }

    public static int realY(int y) {
        return pushed ? (int) Math.round(at.y + y * at.scale) : y;
    }

    public static float realSize(float size) {
        return pushed ? (float) (size * at.scale) : size;
    }

    /** Puts a tooltip where the mouse really is. */
    public static ClientTooltipPositioner tooltip(ClientTooltipPositioner positioner) {
        return drawing == null || at == null || positioner instanceof Moved ? positioner : new Moved(positioner, at);
    }

    private record Moved(ClientTooltipPositioner inner, Place at) implements ClientTooltipPositioner {
        @Override
        public Vector2ic positionTooltip(int screenW, int screenH, int x, int y, int w, int h) {
            if (inner instanceof DefaultTooltipPositioner) {
                return inner.positionTooltip(screenW, screenH, (int) Math.round(at.x + x * at.scale), (int) Math.round(at.y + y * at.scale), w, h);
            }
            // The others know where a button is, in the screen's own pixels.
            Vector2ic spot = inner.positionTooltip(at.w, at.h, x, y, w, h);
            // Far away means hidden.
            if (spot.x() < -5000) return spot;
            return new Vector2i((int) Math.clamp(Math.round(at.x + spot.x() * at.scale), 4, Math.max(4, screenW - w - 4)),
                    (int) Math.clamp(Math.round(at.y + spot.y() * at.scale), 4, Math.max(4, screenH - h - 4)));
        }
    }

    // ---------------------------------------------------------------- mouse

    // Where the mouse really is: what the screen is told, turned back. 26.4 has no other way to ask.

    private static double rawX() {
        Minecraft mc = Minecraft.getInstance();
        Place place = place(mc.gui.screen());
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow());
        return place == null ? x : x * place.scale + place.x;
    }

    private static double rawY() {
        Minecraft mc = Minecraft.getInstance();
        Place place = place(mc.gui.screen());
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        return place == null ? y : y * place.scale + place.y;
    }

    /** The bottom right corner of what is seen. */
    private static double[] corner(Screen screen, @Nullable Place place) {
        int[] panel = FrameHost.panel(screen);
        if (panel != null) {
            double scale = place == null ? 1 : place.scale;
            return new double[]{(realW() + panel[0] * scale) / 2, (realH() + panel[1] * scale) / 2};
        }
        return place == null ? new double[]{realW(), realH()} : new double[]{place.x + place.w * place.scale, place.y + place.h * place.scale};
    }

    private static boolean onGrip(double[] corner, double x, double y) {
        double left = corner[0] - x, up = corner[1] - y;
        return left >= -1 && up >= -1 && left + up <= GRIP;
    }

    private static boolean onBar(Place place, double x, double y) {
        return x >= place.x && x < place.x + place.w * place.scale && y >= place.y - BAR && y < place.y;
    }

    /** A mouse button went down or up. True if the screen shouldn't hear of it. */
    public static boolean button(int button, boolean down) {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.gui.screen();
        if (!down) {
            if (drag == null || button != 1) return false;
            boolean same = screen == dragged;
            stop();
            return same;
        }
        if (button != 1 || !handles(screen) || mc.gui.overlay() != null) return false;
        Place place = place(screen);
        double x = rawX(), y = rawY();
        double[] corner = corner(screen, place);
        if (onGrip(corner, x, y)) {
            start(screen, FrameHost.panel(screen) != null ? Drag.SCALE : Drag.RESIZE, corner[0] - x, corner[1] - y);
            return true;
        }
        if (place == null || !place.window || !onBar(place, x, y)) return false;
        long now = System.currentTimeMillis();
        if (x >= place.x + place.w * place.scale - ICON || now - lastBarClick < 300) {
            full = true;
            save();
            refit(screen);
        } else {
            lastBarClick = now;
            start(screen, Drag.MOVE, place.x - x, place.y - y);
        }
        return true;
    }

    private static void start(Screen screen, Drag what, double dx, double dy) {
        drag = what;
        dragged = screen;
        grabX = dx;
        grabY = dy;
        pressX = rawX();
        pressY = rawY();
        moved = false;
    }

    private static void stop() {
        drag = null;
        dragged = null;
        if (!moved) return;
        // Grabbing the bar again right away is no double-click.
        lastBarClick = 0;
        save();
    }

    /** Keeps what is dragged under the mouse. */
    private static void follow(Screen screen) {
        if (drag == null) return;
        if (screen != dragged) {
            stop();
            return;
        }
        double x = rawX(), y = rawY();
        // A click alone changes nothing.
        if (!moved && Math.abs(x - pressX) + Math.abs(y - pressY) < 2) return;
        moved = true;
        x += grabX;
        y += grabY;
        Place before = place(screen);
        switch (drag) {
            case MOVE -> {
                winX = x;
                winY = y;
            }
            case SCALE -> {
                int[] panel = FrameHost.panel(screen);
                double scale = Math.max((2 * x - realW()) / panel[0], (2 * y - realH()) / panel[1]);
                SAVED.setProperty("scale." + FrameHost.name(screen), Double.toString(limitScale(scale, panel)));
            }
            case RESIZE -> {
                double left = before == null ? 0 : before.x, top = before == null ? 0 : before.y;
                full = left <= 4 && top <= BAR + 4 && x >= realW() - 4 && y >= realH() - 4;
                winX = left;
                winY = Math.max(BAR, top);
                winW = Math.max(LEAST_W, x - left);
                winH = Math.max(LEAST_H, y - winY);
            }
        }
        Place after = place(screen);
        if (before == null ? after != null : after == null || before.w != after.w || before.h != after.h) refit(screen);
    }

    // ---------------------------------------------------------------- new size

    /** Lays the screen out again. Text that was typed stays, even in screens that forget it. */
    private static void refit(Screen screen) {
        List<GuiEventListener> old = new ArrayList<>();
        fields(screen, old, 0);
        List<String> texts = old.stream().map(ScreenFrame::text).toList();
        int focused = screen.getFocused() == null ? -1 : screen.children().indexOf(screen.getFocused());
        // The mixin puts in the size it really gets.
        screen.resize(realW(), realH());
        List<GuiEventListener> now = new ArrayList<>();
        fields(screen, now, 0);
        if (now.size() == texts.size()) {
            for (int i = 0; i < now.size(); i++) {
                if (now.get(i).getClass() != old.get(i).getClass() || text(now.get(i)).equals(texts.get(i))) continue;
                if (now.get(i) instanceof EditBox box) box.setValue(texts.get(i));
                else if (now.get(i) instanceof MultiLineEditBox box) box.setValue(texts.get(i));
            }
        }
        if (focused >= 0 && focused < screen.children().size() && screen.children().get(focused) instanceof EditBox box) screen.setFocused(box);
    }

    private static String text(GuiEventListener field) {
        return field instanceof EditBox box ? box.getValue() : field instanceof MultiLineEditBox box ? box.getValue() : "";
    }

    private static void fields(ContainerEventHandler of, List<GuiEventListener> out, int depth) {
        for (GuiEventListener child : of.children()) {
            if (child instanceof EditBox || child instanceof MultiLineEditBox) out.add(child);
            else if (depth < 4 && child instanceof ContainerEventHandler inner) fields(inner, out, depth + 1);
        }
    }

    // ---------------------------------------------------------------- saving

    private static void load() {
        if (loaded) return;
        loaded = true;
        Path file = FrameHost.file();
        if (!Files.exists(file)) return;
        try (Reader in = Files.newBufferedReader(file)) {
            SAVED.load(in);
            String[] window = SAVED.getProperty("window", "").split(",");
            if (window.length != 4) return;
            winX = Double.parseDouble(window[0]);
            winY = Double.parseDouble(window[1]);
            winW = Double.parseDouble(window[2]);
            winH = Double.parseDouble(window[3]);
            full = false;
        } catch (IOException | IllegalArgumentException e) {
            // Full size then.
        }
    }

    private static void save() {
        if (full) SAVED.remove("window");
        else SAVED.setProperty("window", Math.round(winX) + "," + Math.round(winY) + "," + Math.round(winW) + "," + Math.round(winH));
        Path file = FrameHost.file();
        try {
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file)) {
                SAVED.store(out, "Sizes of the screens, changed by dragging their corner");
            }
        } catch (IOException e) {
            // Only the size is forgotten.
        }
    }
}
