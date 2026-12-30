package tfmadminpanel.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.AdminPresets.Data;
import tfmadminpanel.CmdSpyStore;
import tfmadminpanel.CmdSpyStore.Entry;
import tfmadminpanel.IpLookupService;
import tfmadminpanel.SmartPhLookup;
import tfmadminpanel.compat.CompatWidget;

import java.util.ArrayList;
import java.util.List;

import static tfmadminpanel.ui.SignBookOverlay.drawPillBtn;
import static tfmadminpanel.ui.SignBookOverlay.drawThumbtack;
import static tfmadminpanel.ui.SignBookOverlay.hit;
import static tfmadminpanel.ui.SignBookOverlay.wrapText;

/** The box beside chat with the commands from /cmdspy. An icon until it's opened, and pinned it stays when chat is closed. */
public final class CmdSpyOverlay extends CompatWidget {
    private static final int TILE = 26, HEADER_H = 19, FOOTER_H = 22, GAP = 3, TIME_W = 44;
    private static final int MIN_W = 248, MIN_H = 95;
    private static final int ACCENT = 0xFF5CC8D8, ALERT = 0xFFE05260;
    private static final String[] BAR = {"Only", "TPO", "PH", "IP", "Copy", "Copy all"};
    private static final int[] BAR_COLORS = {0xFF2B6293, 0xFF2A6B50, 0xFF54479A, 0xFF28606F, BoxLook.BASE, BoxLook.BASE};
    private static final double[] BAR_PARTS = {0.18, 0.15, 0.13, 0.13, 0.17};
    private static final String[] MODES = {"Ops", "Admins", "All", "Off"};

    private static final ItemStack ICON = new ItemStack(Items.REPEATING_COMMAND_BLOCK);
    private static final SteadyList<Entry> LIST = new SteadyList<>();
    /** The player whose commands are the only ones shown, or null for everyone. */
    private static @Nullable String only;

    private final int screenW, screenH;
    private boolean dragging, moved, resizing;
    private int grabX, grabY, startX, startY, startW, startH;
    private float startScale;

    public CmdSpyOverlay(int screenW, int screenH) {
        super(0, 0, TILE, TILE, Component.literal("CmdSpy"));
        this.screenW = screenW;
        this.screenH = screenH;
        Data d = AdminPresets.get();
        setPosition(d.cmdSpyX < 0 ? screenW - TILE - 36 : d.cmdSpyX, d.cmdSpyY < 0 ? 70 : d.cmdSpyY);
        syncBounds();
    }

    /** If the open box can be seen right now: in chat, or pinned while no other screen is open. */
    public static boolean isOnScreen() {
        Data d = AdminPresets.get();
        if (!d.cmdSpyOverlayEnabled || !d.cmdSpyExpanded) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof ChatScreen) return true;
        return d.cmdSpyPinned && mc.gui.screen() == null && !mc.gui.hud.isHidden();
    }

    /** Draws the pinned box when chat is closed. The open chat has its own. */
    public static void renderPinned(GuiGraphicsExtractor g) {
        Data d = AdminPresets.get();
        if (!d.cmdSpyPinned || !d.cmdSpyOverlayEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() instanceof ChatScreen || mc.gui.hud.isHidden()) return;
        new CmdSpyOverlay(g.guiWidth(), g.guiHeight()).extractOverlay(g, -99999, -99999, 0.0F);
    }

    // ---------------------------------------------------------------- size and place

    private static boolean expanded() {
        return AdminPresets.get().cmdSpyExpanded;
    }

    private static float scale() {
        return expanded() ? BoxLook.limit(AdminPresets.get().cmdSpyScale) : 1.0F;
    }

    private double localX(double x) {
        return getX() + (x - getX()) / scale();
    }

    private double localY(double y) {
        return getY() + (y - getY()) / scale();
    }

    private void syncBounds() {
        Data d = AdminPresets.get();
        int w = expanded() ? Math.clamp(d.cmdSpyW, MIN_W, Math.max(MIN_W, Math.round((screenW - 8) / scale()))) : TILE;
        int h = expanded() ? Math.min(Math.max(MIN_H, d.cmdSpyH), Math.max(90, Math.round((screenH - 42) / scale()))) : TILE;
        int seenW = Math.round(w * scale()), seenH = Math.round(h * scale());
        setPosition(Math.clamp(getX(), 4, Math.max(4, screenW - seenW - 4)), Math.clamp(getY(), 4, Math.max(4, screenH - seenH - 28)));
        setWidth(w);
        setHeight(h);
    }

    @Override
    public boolean isMouseOver(double mx, double my) {
        return active && visible && mx >= getX() && mx < getX() + Math.round(getWidth() * scale())
                && my >= getY() && my < getY() + Math.round(getHeight() * scale());
    }

    // ---------------------------------------------------------------- rows

    private static List<Entry> entries() {
        List<Entry> all = CmdSpyStore.snapshot();
        if (only != null) all.removeIf(entry -> !entry.player.equals(only));
        return all;
    }

    private static String name(Entry entry) {
        return entry.player + (entry.count > 1 ? " x" + entry.count : "");
    }

    /** The command, which starts beside the name and goes on under it. */
    private static List<String> lines(Font font, Entry entry, int w) {
        return wrapText(font, entry.command, Math.max(30, w - 20 - TIME_W - font.width(name(entry)) - 5), w - 20, 6);
    }

    private static int rowHeight(int lines) {
        return 5 + lines * 10;
    }

    private static int[] barWidths(int w) {
        int room = w - 10, rest = room - (BAR.length - 1) * GAP;
        int[] widths = new int[BAR.length];
        for (int i = 0; i < BAR_PARTS.length; i++) rest -= widths[i] = (int) (room * BAR_PARTS[i]);
        widths[BAR.length - 1] = rest;
        return widths;
    }

    private static int modeWidth(int w) {
        return (w - 10 - (MODES.length - 1) * GAP) / MODES.length;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void extractOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        updateDrag(mouseX, mouseY);
        syncBounds();
        boolean over = !OverlayStack.isCovered(this, mouseX, mouseY) && isMouseOver(mouseX, mouseY);
        Font font = Minecraft.getInstance().font;
        List<Component> tip = expanded() ? extractBox(g, font, over, mouseX, mouseY) : extractTile(g, font, over);
        if (!tip.isEmpty()) g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
    }

    private List<Component> extractTile(GuiGraphicsExtractor g, Font font, boolean over) {
        int unread = CmdSpyStore.unread(), alerts = CmdSpyStore.unreadAlerts();
        BoxLook.tile(g, getX(), getY(), TILE, ICON, ACCENT, over, alerts > 0);
        if (unread > 0) {
            BoxLook.badge(g, font, getX(), getY(), TILE, alerts > 0 ? "!" + Math.min(alerts, 99) : String.valueOf(Math.min(unread, 99)), alerts > 0 ? 0xFFD93848 : 0xFF2B7F8C);
        }
        if (!over) return List.of();
        List<Component> tip = new ArrayList<>();
        tip.add(Component.literal("CmdSpy").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        tip.add(Component.literal("Click to open · Drag to move").withStyle(ChatFormatting.GRAY));
        List<Entry> recent = CmdSpyStore.snapshot();
        for (Entry entry : recent.subList(0, Math.min(4, recent.size()))) {
            tip.add(Component.literal(BoxLook.fit(font, name(entry) + ": " + entry.command, 240)).withStyle(entry.alert ? ChatFormatting.RED : ChatFormatting.WHITE));
        }
        return tip;
    }

    private List<Component> extractBox(GuiGraphicsExtractor g, Font font, boolean over, int mouseX, int mouseY) {
        CmdSpyStore.markRead();
        Data d = AdminPresets.get();
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        int mx = over ? (int) Math.round(localX(mouseX)) : -99999, my = over ? (int) Math.round(localY(mouseY)) : -99999;
        List<Component> tip = List.of();
        float s = scale();
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(s, s);
        g.pose().translate(-x, -y);

        BoxLook.panel(g, x, y, w, h, 0);
        BoxLook.header(g, font, x, y, w, HEADER_H, ICON, "CmdSpy", ACCENT);
        int closeX = x + w - 16, clearX = closeX - 31, scaleX = clearX - 29, hideX = scaleX - 49, pinX = hideX - 16;
        drawPillBtn(g, font, pinX, y + 3, 13, 13, "", d.cmdSpyPinned ? 0xFF6B4A16 : BoxLook.BASE, mx, my);
        drawThumbtack(g, pinX, y + 3, d.cmdSpyPinned);
        if (hit(mx, my, pinX, y + 3, 13, 13)) tip = List.of(Component.literal(d.cmdSpyPinned ? "Unpin" : "Pin: stays on screen when chat is closed"));
        drawPillBtn(g, font, hideX, y + 3, 46, 13, d.hideCmdSpyInChat ? "Hide:ON" : "Hide:OFF", d.hideCmdSpyInChat ? 0xFF2A6B50 : BoxLook.BASE, mx, my);
        if (hit(mx, my, hideX, y + 3, 46, 13)) {
            tip = List.of(Component.literal(d.hideCmdSpyInChat ? "Commands stay out of chat while this box is open" : "Commands also show in chat"),
                    Component.literal("Your /cmdspy regex alerts always do").withStyle(ChatFormatting.GRAY));
        }
        drawPillBtn(g, font, scaleX, y + 3, 27, 13, Math.round(s * 100) + "%", BoxLook.BASE, mx, my);
        drawPillBtn(g, font, clearX, y + 3, 29, 13, "Clear", BoxLook.RED, mx, my);
        drawPillBtn(g, font, closeX, y + 3, 13, 13, "-", BoxLook.BASE, mx, my);

        List<Entry> entries = entries();
        LIST.anchor(entries, over);
        Entry chosen = LIST.selection(entries);
        int top = y + HEADER_H + 2, bottom = y + h - FOOTER_H - 2;
        int last = Math.max(0, entries.size() - 1);
        for (int used = 0, i = entries.size() - 1; i >= 0; i--) {
            used += rowHeight(lines(font, entries.get(i), w).size());
            if (used > bottom - top) break;
            last = i;
        }
        LIST.clamp(entries, last);

        g.enableScissor(x + 1, top, x + w - 1, bottom - 1);
        int ry = top;
        for (int i = LIST.offset; i < entries.size() && ry < bottom; i++) {
            Entry entry = entries.get(i);
            List<String> lines = lines(font, entry, w);
            int rh = rowHeight(lines.size());
            if (ry + rh > bottom && ry > top) break;
            boolean hovered = my < bottom && hit(mx, my, x + 4, ry, w - 8, rh);
            BoxLook.row(g, x + 4, ry, w - 8, rh, i, entry == chosen, hovered, ACCENT);
            if (entry.alert) g.fill(x + 4, ry, x + 6, ry + rh - 1, ALERT);
            String name = name(entry);
            g.text(font, name, x + 9, ry + 3, entry.alert ? 0xFFFF8892 : entry.rank.isEmpty() || entry.rank.equals(CmdSpyStore.POWERTOOL) ? BoxLook.TEXT : ACCENT, false);
            int color = entry.alert ? 0xFFFFCCD2 : 0xFFC9D2DF;
            for (int l = 0; l < lines.size(); l++) {
                g.text(font, lines.get(l), l == 0 ? x + 14 + font.width(name) : x + 9, ry + 3 + l * 10, color, false);
            }
            g.text(font, entry.time, x + w - TIME_W, ry + 3, BoxLook.TEXT_OFF, false);
            if (hovered) tip = details(font, entry);
            ry += rh;
        }
        g.disableScissor();
        if (!entries.isEmpty()) {
            BoxLook.scrollbar(g, x + w - 3, top, bottom - top - 1, 1.0 - last / (double) entries.size(), LIST.offset, last, ACCENT);
        }

        BoxLook.divider(g, x + 4, bottom - 1, w - 8);
        int bx = x + 5, by = bottom + 3;
        if (chosen == null) {
            g.text(font, "No commands yet. Whose do you want to see?", x + 8, top + 4, BoxLook.TEXT_DIM, false);
            int mw = modeWidth(w);
            for (String mode : MODES) {
                drawPillBtn(g, font, bx, by, mw, 15, mode, BoxLook.BASE, mx, my);
                if (hit(mx, my, bx, by, mw, 15)) tip = List.of(Component.literal("Runs /cmdspy " + mode.toLowerCase(java.util.Locale.ROOT)));
                bx += mw + GAP;
            }
        } else {
            int[] widths = barWidths(w);
            for (int i = 0; i < BAR.length; i++) {
                boolean everyone = i == 0 && only != null;
                drawPillBtn(g, font, bx, by, widths[i], 15, everyone ? "Everyone" : BAR[i], everyone ? PanelButton.LIT : BAR_COLORS[i], mx, my);
                if (hit(mx, my, bx, by, widths[i], 15)) {
                    if (i == 0) tip = List.of(Component.literal(only != null ? "Only shows " + only + " now. Click for everyone" : "Only show commands of " + chosen.player));
                    else if (i == 1) tip = List.of(Component.literal("Go to " + chosen.player));
                    else if (i == 5) tip = List.of(Component.literal("Copies every command shown here, oldest first"));
                }
                bx += widths[i] + GAP;
            }
        }
        BoxLook.grip(g, x + w, y + h, resizing ? ACCENT : 0xFF7E8B9D);
        g.pose().popMatrix();
        return tip;
    }

    private static List<Component> details(Font font, Entry entry) {
        List<Component> tip = new ArrayList<>();
        tip.add(Component.literal((entry.rank.isEmpty() ? "" : entry.rank + " ") + entry.player + " (" + entry.time + ")").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        if (entry.alert) tip.add(Component.literal("Matches your /cmdspy regex").withStyle(ChatFormatting.RED));
        if (entry.count > 1) tip.add(Component.literal("Run " + entry.count + " times in a row").withStyle(ChatFormatting.GRAY));
        for (String line : wrapText(font, entry.command, 260, 260, 12)) tip.add(Component.literal(line));
        return tip;
    }

    // ---------------------------------------------------------------- mouse

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!isMouseOver(event.x(), event.y())) return false;
        Minecraft mc = Minecraft.getInstance();
        OverlayStack.restoreChatFocus(mc.gui.screen());
        boolean left = event.button() == 1, right = event.button() == 3;
        if (!expanded()) {
            if (left || right) grab(event);
            return true;
        }
        Data d = AdminPresets.get();
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        double mx = localX(event.x()), my = localY(event.y());
        if (left && hit(mx, my, x + w - 12, y + h - 12, 12, 12)) {
            resizing = true;
            startX = (int) event.x();
            startY = (int) event.y();
            startW = w;
            startH = h;
            startScale = scale();
            return true;
        }
        if (my < y + HEADER_H) {
            int closeX = x + w - 16, clearX = closeX - 31, scaleX = clearX - 29, hideX = scaleX - 49, pinX = hideX - 16;
            if (hit(mx, my, scaleX, y + 3, 27, 13)) {
                d.cmdSpyScale = BoxLook.nextScale(scale(), right ? -1 : 1);
            } else if (left && hit(mx, my, closeX, y + 3, 13, 13)) {
                d.cmdSpyExpanded = false;
            } else if (left && hit(mx, my, clearX, y + 3, 29, 13)) {
                CmdSpyStore.clear();
                only = null;
                LIST.reset();
                return true;
            } else if (left && hit(mx, my, hideX, y + 3, 46, 13)) {
                d.hideCmdSpyInChat = !d.hideCmdSpyInChat;
            } else if (left && hit(mx, my, pinX, y + 3, 13, 13)) {
                d.cmdSpyPinned = !d.cmdSpyPinned;
            } else {
                grab(event);
                return true;
            }
            AdminPresets.save();
            syncBounds();
            return true;
        }
        if (!left) return true;

        List<Entry> entries = entries();
        // One may have come in since the last frame.
        LIST.anchor(entries, true);
        Entry chosen = LIST.selection(entries);
        int top = y + HEADER_H + 2, bottom = y + h - FOOTER_H - 2;
        if (my < bottom) {
            int ry = top;
            for (int i = LIST.offset; i < entries.size() && ry < bottom; i++) {
                int rh = rowHeight(lines(mc.font, entries.get(i), w).size());
                if (ry + rh > bottom && ry > top) break;
                if (my >= ry && my < ry + rh) {
                    LIST.select(entries.get(i));
                    break;
                }
                ry += rh;
            }
            return true;
        }
        int bx = x + 5;
        if (chosen == null) {
            int mw = modeWidth(w);
            for (String mode : MODES) {
                if (hit(mx, my, bx, bottom, mw, FOOTER_H) && mc.getConnection() != null) mc.getConnection().sendCommand("cmdspy " + mode.toLowerCase(java.util.Locale.ROOT));
                bx += mw + GAP;
            }
            return true;
        }
        int[] widths = barWidths(w);
        for (int i = 0; i < widths.length; i++) {
            if (hit(mx, my, bx, bottom, widths[i], FOOTER_H)) {
                barClicked(mc, i, chosen, entries);
                break;
            }
            bx += widths[i] + GAP;
        }
        return true;
    }

    private static void barClicked(Minecraft mc, int button, Entry chosen, List<Entry> entries) {
        switch (button) {
            case 0 -> {
                only = only == null ? chosen.player : null;
                LIST.reset();
                LIST.select(chosen);
            }
            case 1 -> {
                if (mc.getConnection() != null) mc.getConnection().sendCommand("tpo " + chosen.player);
            }
            case 2 -> SmartPhLookup.run(chosen.player);
            case 3 -> IpLookupService.lookupPlayerOrIp(chosen.player);
            case 4 -> copy(mc, chosen.player + ": " + chosen.command, "Copied the command");
            default -> {
                StringBuilder all = new StringBuilder();
                for (Entry entry : entries.reversed()) {
                    all.append('[').append(entry.time).append("] ").append(name(entry)).append(": ").append(entry.command).append('\n');
                }
                copy(mc, all.toString(), "Copied " + entries.size() + " commands");
            }
        }
    }

    private static void copy(Minecraft mc, String text, String done) {
        mc.keyboardHandler.setClipboard(text);
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(done).withStyle(ChatFormatting.AQUA));
    }

    private void grab(MouseButtonEvent event) {
        dragging = true;
        moved = false;
        startX = (int) event.x();
        startY = (int) event.y();
        grabX = startX - getX();
        grabY = startY - getY();
    }

    private void updateDrag(int mouseX, int mouseY) {
        if (resizing) {
            Data d = AdminPresets.get();
            // A sideways drag that wobbles doesn't change the height.
            boolean tall = Math.abs(mouseY - startY) > 3;
            BoxLook.Resized r = BoxLook.resize(startScale, startW, startH,
                    mouseX - startX, tall ? mouseY - startY : 0, MIN_W, MIN_H, tall);
            d.cmdSpyScale = r.scale();
            d.cmdSpyW = r.w();
            if (tall) d.cmdSpyH = r.h();
            syncBounds();
        } else if (dragging) {
            if (Math.abs(mouseX - startX) > 3 || Math.abs(mouseY - startY) > 3) moved = true;
            if (moved) {
                setPosition(mouseX - grabX, mouseY - grabY);
                syncBounds();
            }
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging && !resizing) return false;
        updateDrag((int) event.x(), (int) event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!dragging && !resizing) return false;
        Data d = AdminPresets.get();
        if (dragging && moved) {
            d.cmdSpyX = getX();
            d.cmdSpyY = getY();
        } else if (dragging && !expanded()) {
            d.cmdSpyExpanded = true;
        }
        dragging = false;
        resizing = false;
        AdminPresets.save();
        syncBounds();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (!expanded() || !isMouseOver(mx, my)) return false;
        LIST.scroll(entries(), dy < 0 ? 1 : -1);
        return true;
    }
}
