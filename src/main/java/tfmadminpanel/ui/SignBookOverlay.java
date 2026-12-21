package tfmadminpanel.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.ChatPrefill;
import tfmadminpanel.IpLookupService;
import tfmadminpanel.SignBookSpyStore;
import tfmadminpanel.SignBookSpyStore.Entry;
import tfmadminpanel.SignBookSpyStore.Kind;
import tfmadminpanel.SignBookSpyStore.ServerAction;
import tfmadminpanel.SmartPhLookup;
import tfmadminpanel.compat.CompatWidget;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact, draggable SignSpy & BookSpy extractor drawer attached to ChatScreen.
 * Collapsed by default into a small unobtrusive pill with unread & flagged badges;
 * click to expand, drag to reposition.
 */
public final class SignBookOverlay extends CompatWidget {
    private static final int PILL_W = 86;
    private static final int PILL_H = 18;
    private static final int DRAWER_W = 316;
    private static final int DRAWER_H = 220;
    private static final int ROW_H = 32;
    private static final ItemStack SIGN_ICON = new ItemStack(Items.OAK_SIGN);

    private static boolean expanded = false;
    private static int filterMode = 0; // 0=All, 1=Signs, 2=Books, 3=Flagged
    private static int scrollOffset = 0;

    private final int screenW;
    private final int screenH;
    private boolean dragging;
    private boolean dragMoved;
    private int dragOffX, dragOffY, dragStartX, dragStartY;

    public SignBookOverlay(int screenW, int screenH) {
        super(0, 0, PILL_W, PILL_H, Component.literal("Sign/Book Spy"));
        this.screenW = screenW;
        this.screenH = screenH;
        AdminPresets.Data d = AdminPresets.get();
        int x = d.signBookX < 0 ? (screenW - PILL_W - 6) : d.signBookX;
        int y = d.signBookY < 0 ? 6 : d.signBookY;
        setPosition(x, y);
        syncBounds();
    }

    private void syncBounds() {
        int w = expanded ? Math.min(DRAWER_W, screenW - 8) : PILL_W;
        int h = expanded ? Math.min(DRAWER_H, screenH - 42) : PILL_H;
        int x = Math.clamp(getX(), 4, Math.max(4, screenW - w - 4));
        int y = Math.clamp(getY(), 4, Math.max(4, screenH - h - 28));
        setPosition(x, y);
        setWidth(w);
        setHeight(h);
    }

    private List<Entry> filteredEntries() {
        List<Entry> all = SignBookSpyStore.snapshot();
        if (filterMode == 0) return all;
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) {
            if (filterMode == 1 && e.kind == Kind.SIGN) out.add(e);
            else if (filterMode == 2 && e.kind == Kind.BOOK) out.add(e);
            else if (filterMode == 3 && e.flagged) out.add(e);
        }
        return out;
    }

    @Override
    protected void extractOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        syncBounds();
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();

        if (!expanded) {
            int unread = SignBookSpyStore.unreadCount();
            int flagged = SignBookSpyStore.unreadFlaggedCount();
            boolean hov = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
            int bg = flagged > 0 ? 0xE63D1218 : (hov ? 0xE6252B36 : 0xD9171B22);
            int border = flagged > 0 ? 0xFFFF5555 : (unread > 0 ? 0xFFFFAA33 : 0xFF3A4556);
            g.fill(x, y, x + w, y + h, bg);
            drawBorder(g, x, y, w, h, border);
            g.fakeItem(SIGN_ICON, x + 2, y + 1);
            String label = flagged > 0 ? ("Spy " + unread + " (!" + flagged + ")")
                    : (unread > 0 ? ("Spy (" + unread + ")") : "Sign/Book");
            int color = flagged > 0 ? 0xFFFF7777 : (unread > 0 ? 0xFFFFCC55 : 0xFFC9D4E3);
            g.text(font, label, x + 20, y + 5, color, false);
            if (hov) {
                List<Component> tip = new ArrayList<>();
                tip.add(Component.literal("Sign & Book Spy (" + SignBookSpyStore.snapshot().size() + " captured)")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                tip.add(Component.literal("Left-click to open · Right-drag to move").withStyle(ChatFormatting.GRAY));
                List<Entry> recent = SignBookSpyStore.snapshot();
                for (int i = 0; i < Math.min(4, recent.size()); i++) {
                    Entry re = recent.get(i);
                    String line = (re.kind == Kind.SIGN ? "[S] " : "[B] ") + re.player + ": " + re.summary;
                    if (line.length() > 52) line = line.substring(0, 52) + "...";
                    tip.add(Component.literal(line).withStyle(re.flagged ? ChatFormatting.RED : ChatFormatting.WHITE));
                }
                g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
            }
            return;
        }

        // Expanded compact drawer
        SignBookSpyStore.markRead();
        g.fill(x, y, x + w, y + h, 0xEE11151C);
        drawBorder(g, x, y, w, h, 0xFF39475A);

        // Header bar (18px)
        g.fill(x + 1, y + 1, x + w - 1, y + 18, 0xFF1A212C);
        g.text(font, "Sign & Book Spy", x + 6, y + 5, 0xFFE6EDF5, false);

        // HideChat toggle + Clear + Close buttons in header
        boolean hideOn = AdminPresets.get().hideSignBookInChat;
        int closeX = x + w - 16;
        int clearX = closeX - 34;
        int hideX = clearX - 58;
        drawMiniBtn(g, font, hideX, y + 3, 55, 12, hideOn ? "Hide:ON" : "Hide:OFF",
                hideOn ? 0xFF1F4E3D : 0xFF383E4A, mouseX, mouseY);
        drawMiniBtn(g, font, clearX, y + 3, 31, 12, "Clear", 0xFF3A282D, mouseX, mouseY);
        drawMiniBtn(g, font, closeX, y + 3, 13, 12, "x", 0xFF3A282D, mouseX, mouseY);

        // Filter bar (y + 20 .. y + 34)
        String[] filters = {"All", "Signs", "Books", "Flagged"};
        int fx = x + 5;
        for (int i = 0; i < filters.length; i++) {
            int fw = font.width(filters[i]) + 10;
            int fBg = (filterMode == i)
                    ? (i == 3 ? 0xFF8B2230 : 0xFF285580)
                    : 0xFF1E2530;
            drawMiniBtn(g, font, fx, y + 20, fw, 12, filters[i], fBg, mouseX, mouseY);
            fx += fw + 3;
        }

        // List viewport
        int listY = y + 35;
        int listH = h - 38;
        List<Entry> entries = filteredEntries();
        int maxVisible = Math.max(1, listH / ROW_H);
        int maxScroll = Math.max(0, entries.size() - maxVisible);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
        if (scrollOffset < 0) scrollOffset = 0;

        if (entries.isEmpty()) {
            g.text(font, "No sign or book edits captured yet.", x + 8, listY + 10, 0xFF7D8A9C, false);
            return;
        }

        List<Component> hoverTooltip = null;
        int ry = listY;
        for (int i = scrollOffset; i < entries.size() && ry + ROW_H <= y + h - 2; i++) {
            Entry e = entries.get(i);
            boolean rowHov = mouseX >= x + 4 && mouseX < x + w - 4 && mouseY >= ry && mouseY < ry + ROW_H - 2;
            int rowBg = e.flagged
                    ? (rowHov ? 0xFF3B1A22 : 0xFF2B141A)
                    : (rowHov ? 0xFF212936 : 0xFF171C25);
            g.fill(x + 4, ry, x + w - 4, ry + ROW_H - 2, rowBg);
            drawBorder(g, x + 4, ry, w - 8, ROW_H - 2, e.flagged ? 0xFFAA3344 : 0xFF283242);

            // Top line: [SIGN/BOOK] player (xN) [FLAG] time
            String kindTag = e.kind == Kind.SIGN ? "[S]" : "[B]";
            int kindCol = e.kind == Kind.SIGN ? 0xFFFFB84D : 0xFFD28CFF;
            int tx = x + 7;
            g.text(font, kindTag, tx, ry + 3, kindCol, false);
            tx += font.width(kindTag) + 3;
            g.text(font, e.player, tx, ry + 3, 0xFFFFFFFF, false);
            tx += font.width(e.player) + 4;
            if (e.editCount > 1) {
                String cnt = "x" + e.editCount;
                g.text(font, cnt, tx, ry + 3, 0xFF7FB3FF, false);
                tx += font.width(cnt) + 4;
            }
            if (e.flagged && e.flagReason != null) {
                String fl = "[" + e.flagReason + "]";
                g.text(font, fl, tx, ry + 3, 0xFFFF6677, false);
            }

            // Action buttons on right side of top line: [View/Read] [TPO] [PH] [IP] [Copy]
            int bx = x + w - 7;
            bx -= 26;
            drawMiniBtn(g, font, bx, ry + 2, 24, 11, "Copy", 0xFF283444, mouseX, mouseY);
            bx -= 18;
            drawMiniBtn(g, font, bx, ry + 2, 16, 11, "IP", 0xFF1E3E4C, mouseX, mouseY);
            bx -= 20;
            drawMiniBtn(g, font, bx, ry + 2, 18, 11, "PH", 0xFF2D3652, mouseX, mouseY);
            bx -= 24;
            drawMiniBtn(g, font, bx, ry + 2, 22, 11, "TPO", 0xFF234736, mouseX, mouseY);
            if (!e.actions.isEmpty()) {
                ServerAction sa = e.actions.getLast();
                String sLbl = sa.label().length() > 6 ? sa.label().substring(0, 6) : sa.label();
                int sw = Math.max(24, font.width(sLbl) + 6);
                bx -= (sw + 2);
                drawMiniBtn(g, font, bx, ry + 2, sw, 11, sLbl, 0xFF47371E, mouseX, mouseY);
            }

            // Bottom line: summary text (truncated cleanly)
            String textLine = e.time + "  " + e.summary;
            String clipped = font.plainSubstrByWidth(textLine, w - 16);
            g.text(font, clipped, x + 7, ry + 16, e.flagged ? 0xFFFFCCD0 : 0xFFB8C4D4, false);

            if (rowHov) {
                hoverTooltip = buildTooltip(e);
            }
            ry += ROW_H;
        }

        if (hoverTooltip != null && !hoverTooltip.isEmpty()) {
            g.setComponentTooltipForNextFrame(font, hoverTooltip, mouseX, mouseY);
        }
    }

    private List<Component> buildTooltip(Entry e) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal((e.kind == Kind.SIGN ? "Sign" : "Book") + " by " + e.player + " (" + e.time + ")")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        if (e.flagged && e.flagReason != null) {
            lines.add(Component.literal("Flag: " + e.flagReason).withStyle(ChatFormatting.RED));
        }
        if (e.hoverPreview != null && !e.hoverPreview.isEmpty()) {
            for (String p : e.hoverPreview.split("\\r?\\n")) {
                if (!p.isBlank()) lines.add(Component.literal(p).withStyle(ChatFormatting.WHITE));
            }
        } else {
            lines.add(Component.literal(e.summary).withStyle(ChatFormatting.WHITE));
        }
        if (e.history.size() > 1) {
            lines.add(Component.literal("Recent edits (" + e.editCount + "):").withStyle(ChatFormatting.AQUA));
            for (String h : e.history) {
                lines.add(Component.literal("  " + h).withStyle(ChatFormatting.GRAY));
            }
        }
        return lines;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        if (mx < getX() || mx >= getX() + getWidth() || my < getY() || my >= getY() + getHeight()) {
            return false;
        }

        int x = getX();
        int y = getY();
        int w = getWidth();

        if (!expanded) {
            // In MC 26.3+, MouseButtonEvent.button() is 1-based (1 = left, 2 = right)
            if (event.button() == 2) {
                dragging = true;
                dragMoved = false;
                dragStartX = (int) mx;
                dragStartY = (int) my;
                dragOffX = (int) mx - x;
                dragOffY = (int) my - y;
                return true;
            }
            if (event.button() == 1 || event.button() == 0) {
                expanded = true;
                SignBookSpyStore.markRead();
                syncBounds();
                return true;
            }
            return true;
        }
        if (event.button() != 1 && event.button() != 0) return true;

        // Header buttons
        int closeX = x + w - 16;
        int clearX = closeX - 34;
        int hideX = clearX - 58;
        if (my >= y && my < y + 18) {
            if (hit(mx, my, closeX, y + 3, 13, 12)) {
                expanded = false;
                syncBounds();
                return true;
            }
            if (hit(mx, my, clearX, y + 3, 31, 12)) {
                SignBookSpyStore.clear();
                return true;
            }
            if (hit(mx, my, hideX, y + 3, 55, 12)) {
                AdminPresets.Data d = AdminPresets.get();
                d.hideSignBookInChat = !d.hideSignBookInChat;
                AdminPresets.save();
                return true;
            }
            dragging = true;
            dragMoved = false;
            dragStartX = (int) mx;
            dragStartY = (int) my;
            dragOffX = (int) mx - x;
            dragOffY = (int) my - y;
            return true;
        }

        // Filter bar
        Font font = Minecraft.getInstance().font;
        String[] filters = {"All", "Signs", "Books", "Flagged"};
        int fx = x + 5;
        for (int i = 0; i < filters.length; i++) {
            int fw = font.width(filters[i]) + 10;
            if (hit(mx, my, fx, y + 20, fw, 12)) {
                filterMode = i;
                scrollOffset = 0;
                return true;
            }
            fx += fw + 3;
        }

        // Rows & action buttons
        int listY = y + 35;
        List<Entry> entries = filteredEntries();
        int ry = listY;
        Minecraft mc = Minecraft.getInstance();
        for (int i = scrollOffset; i < entries.size() && ry + ROW_H <= y + getHeight() - 2; i++) {
            Entry e = entries.get(i);
            if (my >= ry && my < ry + ROW_H - 2) {
                int bx = x + w - 7;
                bx -= 26;
                if (hit(mx, my, bx, ry + 2, 24, 11)) {
                    mc.keyboardHandler.setClipboard(e.player + ": " + e.summary);
                    if (mc.player != null) {
                        mc.player.sendOverlayMessage(Component.literal("Copied sign/book text").withStyle(ChatFormatting.AQUA));
                    }
                    return true;
                }
                bx -= 18;
                if (hit(mx, my, bx, ry + 2, 16, 11)) {
                    IpLookupService.lookupPlayerOrIp(e.player);
                    return true;
                }
                bx -= 20;
                if (hit(mx, my, bx, ry + 2, 18, 11)) {
                    SmartPhLookup.run(e.player);
                    return true;
                }
                bx -= 24;
                if (hit(mx, my, bx, ry + 2, 22, 11)) {
                    if (mc.getConnection() != null) mc.getConnection().sendCommand("tpo " + e.player);
                    return true;
                }
                if (!e.actions.isEmpty()) {
                    ServerAction sa = e.actions.getLast();
                    String sLbl = sa.label().length() > 6 ? sa.label().substring(0, 6) : sa.label();
                    int sw = Math.max(24, font.width(sLbl) + 6);
                    bx -= (sw + 2);
                    if (hit(mx, my, bx, ry + 2, sw, 11)) {
                        String cmd = sa.command().startsWith("/") ? sa.command().substring(1) : sa.command();
                        if (sa.suggestOnly()) {
                            ChatPrefill.prefill(mc, cmd);
                        } else if (mc.getConnection() != null) {
                            mc.getConnection().sendCommand(cmd);
                        }
                        return true;
                    }
                }
                return true;
            }
            ry += ROW_H;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return false;
        int mx = (int) event.x();
        int my = (int) event.y();
        if (Math.abs(mx - dragStartX) > 3 || Math.abs(my - dragStartY) > 3) {
            dragMoved = true;
        }
        setPosition(mx - dragOffX, my - dragOffY);
        syncBounds();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!dragging) return false;
        dragging = false;
        AdminPresets.Data d = AdminPresets.get();
        d.signBookX = getX();
        d.signBookY = getY();
        AdminPresets.save();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (!expanded) return false;
        if (mx < getX() || mx >= getX() + getWidth() || my < getY() || my >= getY() + getHeight()) {
            return false;
        }
        scrollOffset += (dy < 0 ? 1 : -1);
        if (scrollOffset < 0) scrollOffset = 0;
        return true;
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void drawMiniBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                    String label, int bg, int mx, int my) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, hov ? (bg | 0x222222) : bg);
        int tw = font.width(label);
        g.text(font, label, x + (w - tw) / 2, y + (h - 8) / 2, 0xFFEAF0F8, false);
    }

    private static void drawBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
