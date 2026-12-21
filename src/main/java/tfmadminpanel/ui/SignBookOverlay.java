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
import tfmadminpanel.AdminPresets.Data;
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
 * Compact, scalable, resizable SignSpy & BookSpy extractor dock styled to match CoreProtect GUI & TFM Macros.
 * Collapsed into a sleek 26x26 rounded Oak Sign icon square with unread/flagged badge;
 * left-click to expand, right-drag to move, corner-drag to resize, scale toggle (65%-100%).
 */
public final class SignBookOverlay extends CompatWidget {
    private static final int COMPACT_SIZE = 26;
    private static final int MIN_W = 240;
    private static final int MAX_W = 440;
    private static final int MIN_H = 120;
    private static final int MAX_H = 360;
    private static final int HEADER_H = 19;
    private static final int TAB_H = 15;
    private static final int ROW_H = 30;
    private static final float[] SCALES = {0.65F, 0.75F, 0.85F, 1.0F};

    private static final ItemStack SIGN_ICON = new ItemStack(Items.OAK_SIGN);
    private static final ItemStack BOOK_ICON = new ItemStack(Items.WRITABLE_BOOK);

    private static boolean expanded = false;
    private static int filterMode = 0; // 0=All, 1=Signs, 2=Books, 3=Flagged
    private static int scrollOffset = 0;

    private final int screenW;
    private final int screenH;
    private boolean dragging;
    private boolean dragMoved;
    private boolean resizing;
    private int dragOffX, dragOffY, dragStartX, dragStartY;
    private int resizeStartX, resizeStartY, resizeStartW, resizeStartH;

    public SignBookOverlay(int screenW, int screenH) {
        super(0, 0, COMPACT_SIZE, COMPACT_SIZE, Component.literal("Sign/Book Spy"));
        this.screenW = screenW;
        this.screenH = screenH;
        Data d = AdminPresets.get();
        if (d.signBookW < MIN_W) d.signBookW = 310;
        if (d.signBookH < MIN_H) d.signBookH = 210;
        int x = d.signBookX < 0 ? (screenW - COMPACT_SIZE - 36) : d.signBookX;
        int y = d.signBookY < 0 ? 6 : d.signBookY;
        setPosition(x, y);
        syncBounds();
    }

    private static float uiScale() {
        if (!expanded) return 1.0F;
        float s = AdminPresets.get().signBookScale;
        return (s < 0.5F || s > 1.25F) ? 0.85F : s;
    }

    private static float nextScale(int delta) {
        float cur = uiScale();
        int best = 0;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < SCALES.length; i++) {
            float diff = Math.abs(SCALES[i] - cur);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return SCALES[(best + delta + SCALES.length) % SCALES.length];
    }

    private double toLocalX(double sx) {
        float s = uiScale();
        return s == 1.0F ? sx : getX() + (sx - getX()) / s;
    }

    private double toLocalY(double sy) {
        float s = uiScale();
        return s == 1.0F ? sy : getY() + (sy - getY()) / s;
    }

    private void syncBounds() {
        Data d = AdminPresets.get();
        int lw = expanded ? Math.clamp(d.signBookW, MIN_W, Math.min(MAX_W, Math.max(MIN_W, screenW - 8))) : COMPACT_SIZE;
        int lh = expanded ? Math.clamp(d.signBookH, MIN_H, Math.min(MAX_H, Math.max(MIN_H, screenH - 42))) : COMPACT_SIZE;
        float s = uiScale();
        int visW = Math.round(lw * s);
        int visH = Math.round(lh * s);
        int x = Math.clamp(getX(), 4, Math.max(4, screenW - visW - 4));
        int y = Math.clamp(getY(), 4, Math.max(4, screenH - visH - 28));
        setPosition(x, y);
        setWidth(lw);
        setHeight(lh);
    }

    public boolean isDraggingOrResizing() {
        return dragging || resizing;
    }

    @Override
    public boolean isMouseOver(double mx, double my) {
        float s = uiScale();
        int visW = Math.round(getWidth() * s);
        int visH = Math.round(getHeight() * s);
        return active && visible && mx >= getX() && mx < getX() + visW && my >= getY() && my < getY() + visH;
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
            boolean hov = mouseX >= x && mouseX < x + COMPACT_SIZE && mouseY >= y && mouseY < y + COMPACT_SIZE;

            int bg = flagged > 0 ? 0xEB2D1418 : (hov ? 0xEB22262E : 0xDE16191F);
            int border = flagged > 0 ? 0xFFE05260 : (unread > 0 ? 0xFFE6A23C : (hov ? 0xFF4A5568 : 0xFF2D333D));
            fillRounded(g, x, y, x + COMPACT_SIZE, y + COMPACT_SIZE, 4, bg);
            drawRoundedBorder(g, x, y, COMPACT_SIZE, COMPACT_SIZE, border);
            g.fakeItem(SIGN_ICON, x + 5, y + 5);

            // Crisp corner badge for unread / flagged count
            if (unread > 0 || flagged > 0) {
                String badge = flagged > 0 ? ("!" + flagged) : String.valueOf(Math.min(unread, 99));
                int bw = Math.max(10, font.width(badge) + 4);
                int bx = x + COMPACT_SIZE - bw + 2;
                int by = y - 2;
                int bCol = flagged > 0 ? 0xFFD93848 : 0xFFD4882A;
                fillRounded(g, bx, by, bx + bw, by + 10, 2, bCol);
                g.text(font, badge, bx + (bw - font.width(badge)) / 2, by + 1, 0xFFFFFFFF, false);
            }

            if (hov) {
                List<Component> tip = new ArrayList<>();
                tip.add(Component.literal("Sign & Book Spy (" + SignBookSpyStore.snapshot().size() + " captured)")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                tip.add(Component.literal("Hide from chat: " + (AdminPresets.get().hideSignBookInChat ? "ON" : "OFF"))
                        .withStyle(AdminPresets.get().hideSignBookInChat ? ChatFormatting.GREEN : ChatFormatting.GRAY));
                tip.add(Component.literal("Left-click to open · Right-drag to move").withStyle(ChatFormatting.GRAY));
                List<Entry> recent = SignBookSpyStore.snapshot();
                for (int i = 0; i < Math.min(4, recent.size()); i++) {
                    Entry re = recent.get(i);
                    String line = (re.kind == Kind.SIGN ? "[S] " : "[B] ") + re.player + ": " + re.summary;
                    if (line.length() > 54) line = line.substring(0, 54) + "...";
                    tip.add(Component.literal(line).withStyle(re.flagged ? ChatFormatting.RED : ChatFormatting.WHITE));
                }
                g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
            }
            return;
        }

        // Expanded dock with whole-window scale transform (identical to CoreProtect GUI & TFM Macros)
        SignBookSpyStore.markRead();
        float s = uiScale();
        int mx = (int) Math.round(toLocalX(mouseX));
        int my = (int) Math.round(toLocalY(mouseY));

        List<Component> hoverTooltip = null;

        g.pose().pushMatrix();
        if (s != 1.0F) {
            g.pose().translate(x, y);
            g.pose().scale(s, s);
            g.pose().translate(-x, -y);
        }

        // Smooth dark obsidian surface + hairline border
        fillRounded(g, x, y, x + w, y + h, 4, 0xEA121418);
        drawRoundedBorder(g, x, y, w, h, 0xFF2B313C);

        // Header bar (19px)
        g.fill(x + 1, y + 1, x + w - 1, y + HEADER_H, 0xFF181B21);
        g.fill(x + 1, y + HEADER_H, x + w - 1, y + HEADER_H + 1, 0xFF262C36);

        List<Entry> all = SignBookSpyStore.snapshot();
        g.text(font, "Sign & Book", x + 6, y + 5, 0xFFF0F4F8, false);
        String countStr = "· " + all.size();
        g.text(font, countStr, x + 6 + font.width("Sign & Book") + 4, y + 5, 0xFF8B95A5, false);

        // Header pills: Hide:ON | 85% | Clear | -
        boolean hideOn = AdminPresets.get().hideSignBookInChat;
        String scaleStr = Math.round(s * 100) + "%";
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int hideX = scaleX - 49;
        drawPillBtn(g, font, hideX, y + 3, 46, 13, hideOn ? "Hide:ON" : "Hide:OFF",
                hideOn ? 0xFF1D4B3B : 0xFF282E38, mx, my);
        drawPillBtn(g, font, scaleX, y + 3, 27, 13, scaleStr, 0xFF252B35, mx, my);
        drawPillBtn(g, font, clearX, y + 3, 29, 13, "Clear", 0xFF3A2329, mx, my);
        drawPillBtn(g, font, collapseX, y + 3, 13, 13, "-", 0xFF282E38, mx, my);

        // Filter tab bar (CoreProtect style: subtle fill + colored bottom underline on active)
        int tabY = y + HEADER_H + 1;
        String[] filters = {"All", "Signs", "Books", "Flagged"};
        int tabW = (w - 8) / filters.length;
        for (int i = 0; i < filters.length; i++) {
            int tx = x + 4 + i * tabW;
            boolean active = (filterMode == i);
            boolean thov = hit(mx, my, tx, tabY, tabW - 2, TAB_H);
            if (active) {
                g.fill(tx, tabY, tx + tabW - 2, tabY + TAB_H, 0x26FFFFFF);
                int accent = (i == 3) ? 0xFFE05260 : 0xFF4BA3E3;
                g.fill(tx + 2, tabY + TAB_H - 2, tx + tabW - 4, tabY + TAB_H, accent);
            } else if (thov) {
                g.fill(tx, tabY, tx + tabW - 2, tabY + TAB_H, 0x16FFFFFF);
            }
            int col = active ? 0xFFF2F5FA : (thov ? 0xFFD2DBE6 : 0xFF8C97A8);
            int tw = font.width(filters[i]);
            g.text(font, filters[i], tx + (tabW - 2 - tw) / 2, tabY + 3, col, false);
        }
        g.fill(x + 1, tabY + TAB_H, x + w - 1, tabY + TAB_H + 1, 0xFF232832);

        // List viewport
        int listY = tabY + TAB_H + 3;
        int listBottom = y + h - 10;
        int listH = Math.max(ROW_H, listBottom - listY);
        List<Entry> entries = filteredEntries();
        int maxVisible = Math.max(1, listH / ROW_H);
        int maxScroll = Math.max(0, entries.size() - maxVisible);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
        if (scrollOffset < 0) scrollOffset = 0;

        if (entries.isEmpty()) {
            g.text(font, "No sign or book edits captured yet.", x + 8, listY + 10, 0xFF7A8596, false);
        } else {
            int ry = listY;
            for (int i = scrollOffset; i < entries.size() && ry + ROW_H <= listBottom + 2; i++) {
                Entry e = entries.get(i);
                boolean rowHov = hit(mx, my, x + 4, ry, w - 8, ROW_H - 2);
                int rowBg = e.flagged
                        ? (rowHov ? 0xFF3A1A22 : 0xFF27141A)
                        : (rowHov ? 0xFF222730 : ((i % 2 == 0) ? 0xFF171A21 : 0xFF14171D));
                fillRounded(g, x + 4, ry, x + w - 4, ry + ROW_H - 2, 2, rowBg);
                if (e.flagged) {
                    g.fill(x + 4, ry + 1, x + 6, ry + ROW_H - 3, 0xFFE05260);
                }

                // Item icon (Oak Sign or Writable Book)
                g.fakeItem(e.kind == Kind.SIGN ? SIGN_ICON : BOOK_ICON, x + 6, ry + 6);

                // Top line: player (xN) [FLAG]
                int tx = x + 24;
                g.text(font, e.player, tx, ry + 3, 0xFFF0F4F8, false);
                tx += font.width(e.player) + 4;
                if (e.editCount > 1) {
                    String cnt = "x" + e.editCount;
                    g.text(font, cnt, tx, ry + 3, 0xFF6DB8FF, false);
                    tx += font.width(cnt) + 4;
                }
                if (e.flagged && e.flagReason != null) {
                    String fl = "[" + e.flagReason + "]";
                    g.text(font, fl, tx, ry + 3, 0xFFFF6B7A, false);
                }

                // Compact action buttons on right of top line: [View/Read] [TPO] [PH] [IP] [Copy]
                int bx = x + w - 7;
                bx -= 24;
                drawPillBtn(g, font, bx, ry + 2, 22, 11, "Copy", 0xFF262D38, mx, my);
                bx -= 17;
                drawPillBtn(g, font, bx, ry + 2, 15, 11, "IP", 0xFF1D3A47, mx, my);
                bx -= 19;
                drawPillBtn(g, font, bx, ry + 2, 17, 11, "PH", 0xFF29324B, mx, my);
                bx -= 23;
                drawPillBtn(g, font, bx, ry + 2, 21, 11, "TPO", 0xFF1F4435, mx, my);
                if (!e.actions.isEmpty()) {
                    ServerAction sa = e.actions.getLast();
                    String sLbl = sa.label().length() > 6 ? sa.label().substring(0, 6) : sa.label();
                    int sw = Math.max(22, font.width(sLbl) + 6);
                    bx -= (sw + 2);
                    drawPillBtn(g, font, bx, ry + 2, sw, 11, sLbl, 0xFF47361E, mx, my);
                }

                // Bottom line: time + summary
                String textLine = e.time + "  " + e.summary;
                String clipped = font.plainSubstrByWidth(textLine, w - 32);
                g.text(font, clipped, x + 24, ry + 15, e.flagged ? 0xFFFFCFD4 : 0xFFA7B2C2, false);

                if (rowHov) {
                    hoverTooltip = buildTooltip(e);
                }
                ry += ROW_H;
            }
        }

        // Subtle resize grip in bottom-right corner
        g.fill(x + w - 8, y + h - 3, x + w - 2, y + h - 2, 0xFF4B5566);
        g.fill(x + w - 5, y + h - 6, x + w - 2, y + h - 5, 0xFF4B5566);

        g.pose().popMatrix();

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
        double smx = event.x();
        double smy = event.y();
        if (!isMouseOver(smx, smy)) {
            return false;
        }

        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();
        int btn = event.button();
        boolean isRight = (btn == 2);
        boolean isLeft = (btn == 1 || btn == 0);

        if (!expanded) {
            if (isRight) {
                dragging = true;
                dragMoved = false;
                dragStartX = (int) smx;
                dragStartY = (int) smy;
                dragOffX = (int) smx - x;
                dragOffY = (int) smy - y;
                return true;
            }
            if (isLeft) {
                expanded = true;
                SignBookSpyStore.markRead();
                syncBounds();
                return true;
            }
            return true;
        }

        double mx = toLocalX(smx);
        double my = toLocalY(smy);

        // Bottom-right resize grip
        if (isLeft && hit(mx, my, x + w - 12, y + h - 12, 12, 12)) {
            resizing = true;
            resizeStartX = (int) smx;
            resizeStartY = (int) smy;
            resizeStartW = w;
            resizeStartH = h;
            return true;
        }

        // Header bar
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int hideX = scaleX - 49;
        if (my >= y && my < y + HEADER_H) {
            if (isLeft && hit(mx, my, collapseX, y + 3, 13, 13)) {
                expanded = false;
                syncBounds();
                return true;
            }
            if (isLeft && hit(mx, my, clearX, y + 3, 29, 13)) {
                SignBookSpyStore.clear();
                return true;
            }
            if (hit(mx, my, scaleX, y + 3, 27, 13)) {
                Data d = AdminPresets.get();
                d.signBookScale = nextScale(isRight ? -1 : 1);
                AdminPresets.save();
                syncBounds();
                return true;
            }
            if (isLeft && hit(mx, my, hideX, y + 3, 46, 13)) {
                Data d = AdminPresets.get();
                d.hideSignBookInChat = !d.hideSignBookInChat;
                AdminPresets.save();
                return true;
            }
            dragging = true;
            dragMoved = false;
            dragStartX = (int) smx;
            dragStartY = (int) smy;
            dragOffX = (int) smx - x;
            dragOffY = (int) smy - y;
            return true;
        }

        if (!isLeft) return true;

        // Filter tabs
        int tabY = y + HEADER_H + 1;
        int tabW = (w - 8) / 4;
        if (my >= tabY && my < tabY + TAB_H) {
            int idx = (int) ((mx - (x + 4)) / tabW);
            if (idx >= 0 && idx < 4) {
                filterMode = idx;
                scrollOffset = 0;
            }
            return true;
        }

        // Rows & action buttons
        Font font = Minecraft.getInstance().font;
        Minecraft mc = Minecraft.getInstance();
        int listY = tabY + TAB_H + 3;
        int listBottom = y + h - 10;
        List<Entry> entries = filteredEntries();
        int ry = listY;
        for (int i = scrollOffset; i < entries.size() && ry + ROW_H <= listBottom + 2; i++) {
            Entry e = entries.get(i);
            if (my >= ry && my < ry + ROW_H - 2) {
                int bx = x + w - 7;
                bx -= 24;
                if (hit(mx, my, bx, ry + 2, 22, 11)) {
                    mc.keyboardHandler.setClipboard(e.player + ": " + e.summary);
                    if (mc.player != null) {
                        mc.player.sendOverlayMessage(Component.literal("Copied sign/book text").withStyle(ChatFormatting.AQUA));
                    }
                    return true;
                }
                bx -= 17;
                if (hit(mx, my, bx, ry + 2, 15, 11)) {
                    IpLookupService.lookupPlayerOrIp(e.player);
                    return true;
                }
                bx -= 19;
                if (hit(mx, my, bx, ry + 2, 17, 11)) {
                    SmartPhLookup.run(e.player);
                    return true;
                }
                bx -= 23;
                if (hit(mx, my, bx, ry + 2, 21, 11)) {
                    if (mc.getConnection() != null) mc.getConnection().sendCommand("tpo " + e.player);
                    return true;
                }
                if (!e.actions.isEmpty()) {
                    ServerAction sa = e.actions.getLast();
                    String sLbl = sa.label().length() > 6 ? sa.label().substring(0, 6) : sa.label();
                    int sw = Math.max(22, font.width(sLbl) + 6);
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
        if (resizing) {
            float s = uiScale();
            int dw = Math.round((float) (event.x() - resizeStartX) / s);
            int dh = Math.round((float) (event.y() - resizeStartY) / s);
            Data d = AdminPresets.get();
            d.signBookW = Math.clamp(resizeStartW + dw, MIN_W, MAX_W);
            d.signBookH = Math.clamp(resizeStartH + dh, MIN_H, MAX_H);
            syncBounds();
            return true;
        }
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
        if (resizing) {
            resizing = false;
            AdminPresets.save();
            return true;
        }
        if (!dragging) return false;
        dragging = false;
        Data d = AdminPresets.get();
        d.signBookX = getX();
        d.signBookY = getY();
        AdminPresets.save();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (!expanded || !isMouseOver(mx, my)) return false;
        scrollOffset += (dy < 0 ? 1 : -1);
        if (scrollOffset < 0) scrollOffset = 0;
        return true;
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void drawPillBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                    String label, int bg, int mx, int my) {
        boolean hov = hit(mx, my, x, y, w, h);
        fillRounded(g, x, y, x + w, y + h, 2, hov ? (bg | 0x202020) : bg);
        int tw = font.width(label);
        g.text(font, label, x + (w - tw) / 2, y + (h - 8) / 2, 0xFFEAF0F8, false);
    }

    private static void fillRounded(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int r, int color) {
        if (r <= 1 || x1 - x0 < r * 2 || y1 - y0 < r * 2) {
            g.fill(x0, y0, x1, y1, color);
            return;
        }
        g.fill(x0 + 1, y0, x1 - 1, y1, color);
        g.fill(x0, y0 + 1, x0 + 1, y1 - 1, color);
        g.fill(x1 - 1, y0 + 1, x1, y1 - 1, color);
    }

    private static void drawRoundedBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + 1, color);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }
}
