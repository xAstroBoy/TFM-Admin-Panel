package tfmadminpanel.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.AdminPresets.Data;
import tfmadminpanel.ChatPrefill;
import tfmadminpanel.IpLookupService;
import tfmadminpanel.PunishmentHistoryStore;
import tfmadminpanel.PunishmentHistoryStore.Entry;
import tfmadminpanel.PunishmentHistoryStore.Snapshot;
import tfmadminpanel.SmartPhLookup;
import tfmadminpanel.compat.CompatWidget;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CoreProtect-styled scrollable Punishment History HUD that takes over TFM 7.0.0-Volt's /ph Written Book GUI.
 * - Collapsed: 26x26 rounded Enchanted Book icon square with record count / red points badge.
 * - Expanded: compact 18px single-line table (Type | By | Reason | When), filter tabs (All | Bans | Temp | Other | Revoked),
 *   full-details hover card, whole-window scale (65%-100%), draggable header, corner resize, and bottom action bar.
 */
public final class PunishmentHudOverlay extends CompatWidget {
    private static final int COMPACT_SIZE = 26;
    private static final int MIN_W = 280;
    private static final int MAX_W = 500;
    private static final int HEADER_H = 19;
    private static final int TAB_H = 15;
    private static final int COL_H = 13;
    private static final int ROW_H = 18;
    private static final int FOOTER_H = 22;
    private static final int MAX_VISIBLE_ROWS = 10;
    private static final float[] SCALES = {0.65F, 0.75F, 0.85F, 1.0F};

    private static final ItemStack BOOK_ICON = new ItemStack(Items.ENCHANTED_BOOK);

    private static int filterMode = 0; // 0=All, 1=Bans, 2=Temp, 3=Other, 4=Revoked
    private static int scrollOffset = 0;
    private static int selectedIndex = 0;

    private final int screenW;
    private final int screenH;
    private boolean dragging;
    private boolean dragMoved;
    private boolean resizing;
    private int dragOffX, dragOffY, dragStartX, dragStartY;
    private int resizeStartX, resizeStartW;

    public static void requestExpand() {
        setExpanded(true);
        filterMode = 0;
        scrollOffset = 0;
        selectedIndex = 0;
    }

    public PunishmentHudOverlay(int screenW, int screenH) {
        super(0, 0, COMPACT_SIZE, COMPACT_SIZE, Component.literal("Punishment HUD"));
        this.screenW = screenW;
        this.screenH = screenH;
        Data d = AdminPresets.get();
        if (d.phHudW < MIN_W) d.phHudW = 360;
        int x = d.phHudX < 0 ? (screenW - COMPACT_SIZE - 36) : d.phHudX;
        int y = d.phHudY < 0 ? 38 : d.phHudY;
        setPosition(x, y);
        syncBounds();
    }

    /** Saved in the config so the panel stays open (or closed) after a rejoin or restart. */
    private static boolean isExpanded() {
        return AdminPresets.get().phHudExpanded;
    }

    private static void setExpanded(boolean open) {
        if (AdminPresets.get().phHudExpanded == open) return;
        AdminPresets.get().phHudExpanded = open;
        AdminPresets.save();
    }

    private static float uiScale() {
        if (!isExpanded()) return 1.0F;
        float s = AdminPresets.get().phHudScale;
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

    private int desiredExpandedHeight() {
        int count = filteredEntries().size();
        int rows = Math.clamp(Math.max(1, count), 1, MAX_VISIBLE_ROWS);
        return HEADER_H + TAB_H + COL_H + rows * ROW_H + FOOTER_H + 8;
    }

    private void syncBounds() {
        Data d = AdminPresets.get();
        int lw = isExpanded() ? Math.clamp(d.phHudW, MIN_W, Math.min(MAX_W, Math.max(MIN_W, screenW - 8))) : COMPACT_SIZE;
        int lh = isExpanded() ? Math.min(desiredExpandedHeight(), Math.max(96, screenH - 42)) : COMPACT_SIZE;
        float s = uiScale();
        int visW = Math.round(lw * s);
        int visH = Math.round(lh * s);
        int x = Math.clamp(getX(), 4, Math.max(4, screenW - visW - 4));
        int y = Math.clamp(getY(), 4, Math.max(4, screenH - visH - 28));
        setPosition(x, y);
        setWidth(lw);
        setHeight(lh);
    }

    @Override
    public boolean isMouseOver(double mx, double my) {
        float s = uiScale();
        int visW = Math.round(getWidth() * s);
        int visH = Math.round(getHeight() * s);
        return active && visible && mx >= getX() && mx < getX() + visW && my >= getY() && my < getY() + visH;
    }

    private static boolean isRevoked(Entry e) {
        return e.source() != null && e.source().startsWith("REVOKED:");
    }

    private List<Entry> filteredEntries() {
        List<Entry> all = PunishmentHistoryStore.snapshot().entries();
        if (filterMode == 0) return all;
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) {
            String u = e.type() == null ? "" : e.type().toUpperCase(Locale.ROOT);
            boolean rev = isRevoked(e);
            if (filterMode == 1 && (u.equals("BAN") || u.contains("PERM") || u.contains("IP"))) out.add(e);
            else if (filterMode == 2 && (u.contains("TEMP") || u.contains("BANISH"))) out.add(e);
            else if (filterMode == 3 && !u.equals("BAN") && !u.contains("PERM") && !u.contains("IP") && !u.contains("TEMP") && !u.contains("BANISH")) out.add(e);
            else if (filterMode == 4 && rev) out.add(e);
        }
        return out;
    }

    @Override
    protected void extractOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        updateActiveDrag(mouseX, mouseY);
        syncBounds();
        boolean covered = OverlayStack.isCovered(this, mouseX, mouseY);
        int effMouseX = covered ? -99999 : mouseX;
        int effMouseY = covered ? -99999 : mouseY;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();

        Snapshot snap = PunishmentHistoryStore.snapshot();
        String pts = PunishmentHistoryStore.pointsText();
        boolean highPts = PunishmentHistoryStore.pointsExceeded();

        if (!isExpanded()) {
            int count = snap.entries().size();
            boolean hov = effMouseX >= x && effMouseX < x + COMPACT_SIZE && effMouseY >= y && effMouseY < y + COMPACT_SIZE;
            int bg = highPts ? 0xEB2D1418 : (hov ? 0xEB22262E : 0xDE16191F);
            int border = highPts ? 0xFFE05260 : (count > 0 ? 0xFF8C6EFF : (hov ? 0xFF4A5568 : 0xFF2D333D));
            fillRounded(g, x, y, x + COMPACT_SIZE, y + COMPACT_SIZE, 4, bg);
            drawRoundedBorder(g, x, y, COMPACT_SIZE, COMPACT_SIZE, border);
            g.fakeItem(BOOK_ICON, x + 5, y + 5);

            if (count > 0) {
                String badge = String.valueOf(Math.min(count, 99));
                int bw = Math.max(10, font.width(badge) + 4);
                int bx = x + COMPACT_SIZE - bw + 2;
                int by = y - 2;
                fillRounded(g, bx, by, bx + bw, by + 10, 2, highPts ? 0xFFD93848 : 0xFF6B4FE0);
                g.text(font, badge, bx + (bw - font.width(badge)) / 2, by + 1, 0xFFFFFFFF, false);
            }

            if (hov) {
                List<Component> tip = new ArrayList<>();
                String title = snap.target().isBlank()
                        ? "Punishment HUD (empty)"
                        : ("PH: " + snap.target() + " (" + count + " records" + (pts.isEmpty() ? "" : (", " + pts + " pts")) + ")");
                tip.add(Component.literal(title).withStyle(highPts ? ChatFormatting.RED : ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
                tip.add(Component.literal("Click to open · Drag to move").withStyle(ChatFormatting.GRAY));
                g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
            }
            return;
        }

        float s = uiScale();
        int mx = covered ? -99999 : (int) Math.round(toLocalX(mouseX));
        int my = covered ? -99999 : (int) Math.round(toLocalY(mouseY));
        List<Component> hoverTooltip = null;

        g.pose().pushMatrix();
        if (s != 1.0F) {
            g.pose().translate(x, y);
            g.pose().scale(s, s);
            g.pose().translate(-x, -y);
        }

        // CoreProtect-matching dark charcoal panel
        fillRounded(g, x, y, x + w, y + h, 3, 0xEE14161A);
        drawRoundedBorder(g, x, y, w, h, 0xFF2B303A);

        // Header bar (draggable)
        g.fill(x + 1, y + 1, x + w - 1, y + HEADER_H, 0xFF191C22);
        g.fill(x + 1, y + HEADER_H, x + w - 1, y + HEADER_H + 1, 0xFF262B34);

        String headerName = snap.target().isBlank() ? "PH" : ("PH · " + snap.target());
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int bookX = scaleX - 49;

        int maxTitleW = Math.max(40, bookX - (x + 6) - (pts.isEmpty() ? 4 : font.width(pts) + 12));
        String clippedTitle = font.plainSubstrByWidth(headerName, maxTitleW);
        g.text(font, clippedTitle, x + 6, y + 5, 0xFFF0F4F8, false);
        if (!pts.isEmpty()) {
            int px = x + 6 + font.width(clippedTitle) + 5;
            int pw = font.width(pts) + 6;
            fillRounded(g, px, y + 3, px + pw, y + 16, 2, highPts ? 0xFF6E1E28 : 0xFF262D38);
            g.text(font, pts, px + 3, y + 5, highPts ? 0xFFFF7A85 : 0xFFB8C4D4, false);
        }

        boolean takeoverOn = AdminPresets.get().phBookTakeover;
        String scaleStr = Math.round(s * 100) + "%";
        drawPillBtn(g, font, bookX, y + 3, 46, 13, takeoverOn ? "Book:HUD" : "Book:Off",
                takeoverOn ? 0xFF2E2A5C : 0xFF2B313B, mx, my);
        drawPillBtn(g, font, scaleX, y + 3, 27, 13, scaleStr, 0xFF282E38, mx, my);
        drawPillBtn(g, font, clearX, y + 3, 29, 13, "Clear", 0xFF3E242A, mx, my);
        drawPillBtn(g, font, collapseX, y + 3, 13, 13, "-", 0xFF2B313B, mx, my);

        // Filter tabs
        int tabY = y + HEADER_H + 1;
        String[] filters = {"All (" + snap.entries().size() + ")", "Bans", "Temp", "Other", "Revoked"};
        int tabW = (w - 8) / filters.length;
        for (int i = 0; i < filters.length; i++) {
            int tx = x + 4 + i * tabW;
            boolean active = (filterMode == i);
            boolean thov = hit(mx, my, tx, tabY, tabW - 2, TAB_H);
            if (active) {
                g.fill(tx, tabY, tx + tabW - 2, tabY + TAB_H, 0x26FFFFFF);
                g.fill(tx + 2, tabY + TAB_H - 2, tx + tabW - 4, tabY + TAB_H, i == 1 ? 0xFFE05260 : 0xFF8C6EFF);
            } else if (thov) {
                g.fill(tx, tabY, tx + tabW - 2, tabY + TAB_H, 0x16FFFFFF);
            }
            int col = active ? 0xFFF2F5FA : (thov ? 0xFFD2DBE6 : 0xFF8C97A8);
            int tw = font.width(filters[i]);
            g.text(font, filters[i], tx + (tabW - 2 - tw) / 2, tabY + 3, col, false);
        }

        // Column header: Type | By | Reason | When
        int colY = tabY + TAB_H + 1;
        int typeColX = x + 8;
        int byColX = x + 70;
        int reasonColX = x + 136;
        int whenColX = x + w - 58;
        g.text(font, "Type", typeColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "By", byColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "Reason", reasonColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "When", whenColX, colY + 2, 0xFF8D98A8, false);
        g.fill(x + 4, colY + COL_H - 1, x + w - 4, colY + COL_H, 0xFF252A34);

        // Scrollable 18px rows
        int listY = colY + COL_H + 1;
        int footerY = y + h - FOOTER_H - 2;
        List<Entry> entries = filteredEntries();
        if (selectedIndex >= entries.size()) selectedIndex = Math.max(0, entries.size() - 1);
        int maxScroll = Math.max(0, entries.size() - MAX_VISIBLE_ROWS);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
        if (scrollOffset < 0) scrollOffset = 0;

        if (entries.isEmpty()) {
            g.text(font, snap.target().isBlank() ? "Run /ph <player> to load history." : "No matching records.",
                    x + 8, listY + 4, 0xFF7A8596, false);
        } else {
            int ry = listY;
            for (int i = scrollOffset; i < entries.size() && ry + ROW_H <= footerY; i++) {
                Entry e = entries.get(i);
                boolean sel = (i == selectedIndex);
                boolean rev = isRevoked(e);
                boolean rowHov = hit(mx, my, x + 4, ry, w - 8, ROW_H);
                int rowBg = sel ? 0xFF272B42
                        : (rowHov ? 0xFF222730 : ((i % 2 == 0) ? 0xFF181B22 : 0xFF14171D));
                g.fill(x + 4, ry, x + w - 4, ry + ROW_H - 1, rowBg);
                int accent = rev ? 0xFF666F7D : PunishmentHistoryStore.typeColor(e.type());
                g.fill(x + 4, ry, x + 6, ry + ROW_H - 1, sel ? 0xFF8C6EFF : accent);

                String typeLbl = rev ? ("[REV] " + e.type()) : e.type();
                g.text(font, font.plainSubstrByWidth(typeLbl, byColX - typeColX - 4),
                        typeColX, ry + 5, rev ? 0xFF7A8390 : accent, false);

                g.text(font, font.plainSubstrByWidth(e.actor(), reasonColX - byColX - 4),
                        byColX, ry + 5, rev ? 0xFF7A8390 : 0xFFE5ECF5, false);

                String rText = (e.reason() == null || e.reason().isBlank()) ? "No reason" : e.reason();
                g.text(font, font.plainSubstrByWidth(rText, Math.max(30, whenColX - reasonColX - 6)),
                        reasonColX, ry + 5, rev ? 0xFF7A8390 : 0xFFC5CFD9, false);

                String whenLbl = (e.appliedRelative() != null && !e.appliedRelative().isBlank())
                        ? e.appliedRelative() : e.dateShort();
                g.text(font, font.plainSubstrByWidth(whenLbl, 52),
                        whenColX, ry + 5, 0xFF8C97A8, false);

                if (rowHov) {
                    hoverTooltip = buildTooltip(e);
                }
                ry += ROW_H;
            }
        }

        // Bottom action bar: Revoke | TPO | Alts | IP | Copy | .txt
        g.fill(x + 4, footerY - 1, x + w - 4, footerY, 0xFF252A34);
        Entry sel = (!entries.isEmpty() && selectedIndex >= 0 && selectedIndex < entries.size())
                ? entries.get(selectedIndex) : null;
        String target = !snap.target().isBlank() ? snap.target() : (sel != null ? sel.target() : "");
        int btnY = footerY + 3;
        int btnH = 15;
        int bx = x + 5;
        int availW = w - 18;
        int gap = 3;
        int revW = (int) (availW * 0.21);
        int tpoW = (int) (availW * 0.15);
        int altsW = (int) (availW * 0.15);
        int ipW = (int) (availW * 0.14);
        int copyW = (int) (availW * 0.16);
        int txtW = availW - revW - tpoW - altsW - ipW - copyW - gap * 5;

        String revLbl = (sel != null && sel.number() > 0) ? ("Rev #" + sel.number()) : "Revoke";
        drawPillBtn(g, font, bx, btnY, revW, btnH, revLbl, sel != null ? 0xFF4A2530 : 0xFF232730, mx, my);
        bx += revW + gap;
        drawPillBtn(g, font, bx, btnY, tpoW, btnH, "TPO", !target.isBlank() ? 0xFF1F543D : 0xFF232730, mx, my);
        bx += tpoW + gap;
        drawPillBtn(g, font, bx, btnY, altsW, btnH, "Alts", !target.isBlank() ? 0xFF2D3958 : 0xFF232730, mx, my);
        bx += altsW + gap;
        drawPillBtn(g, font, bx, btnY, ipW, btnH, "IP", !target.isBlank() ? 0xFF1E4454 : 0xFF232730, mx, my);
        bx += ipW + gap;
        drawPillBtn(g, font, bx, btnY, copyW, btnH, "Copy", sel != null ? 0xFF2D333E : 0xFF232730, mx, my);
        bx += copyW + gap;
        drawPillBtn(g, font, bx, btnY, txtW, btnH, ".txt", !snap.entries().isEmpty() ? 0xFF284632 : 0xFF232730, mx, my);

        // Resize grip
        g.fill(x + w - 8, y + h - 3, x + w - 2, y + h - 2, 0xFF4F5A6B);
        g.fill(x + w - 5, y + h - 6, x + w - 2, y + h - 5, 0xFF4F5A6B);

        g.pose().popMatrix();

        if (hoverTooltip != null && !hoverTooltip.isEmpty()) {
            g.setComponentTooltipForNextFrame(font, hoverTooltip, mouseX, mouseY);
        }
    }

    private List<Component> buildTooltip(Entry e) {
        List<Component> lines = new ArrayList<>();
        String head = "#" + e.number() + " " + e.type() + (isRevoked(e) ? " [REVOKED]" : "");
        lines.add(Component.literal(head).withStyle(isRevoked(e) ? ChatFormatting.GRAY : ChatFormatting.RED, ChatFormatting.BOLD));
        lines.add(Component.literal("Target: " + e.target() + "  |  By: " + e.actor()).withStyle(ChatFormatting.WHITE));
        lines.add(Component.literal("Date: " + e.appliedRaw() + " (" + e.appliedRelative() + ")").withStyle(ChatFormatting.AQUA));
        if (e.expiresRaw() != null && !e.expiresRaw().isBlank() && !"N/A".equals(e.expiresRaw())) {
            lines.add(Component.literal("Length: " + e.expiresRaw()).withStyle(ChatFormatting.GOLD));
        }
        if (isRevoked(e)) {
            lines.add(Component.literal(e.source()).withStyle(ChatFormatting.RED));
        }
        lines.add(Component.literal("Reason: " + (e.reason().isBlank() ? "No reason provided." : e.reason())).withStyle(ChatFormatting.GRAY));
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
        boolean isLeft = (btn == 1);
        boolean isRight = (btn == 3);
        OverlayStack.restoreChatFocus(Minecraft.getInstance().gui.screen());

        if (!isExpanded()) {
            if (isLeft || isRight) {
                dragging = true;
                dragMoved = false;
                dragStartX = (int) smx;
                dragStartY = (int) smy;
                dragOffX = (int) smx - x;
                dragOffY = (int) smy - y;
                return true;
            }
            return true;
        }

        double mx = toLocalX(smx);
        double my = toLocalY(smy);

        // Resize grip
        if (isLeft && hit(mx, my, x + w - 12, y + h - 12, 12, 12)) {
            resizing = true;
            resizeStartX = (int) smx;
            resizeStartW = w;
            return true;
        }

        // Header bar
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int bookX = scaleX - 49;
        if (my >= y && my < y + HEADER_H) {
            if (isLeft && hit(mx, my, collapseX, y + 3, 13, 13)) {
                setExpanded(false);
                dragging = false;
                resizing = false;
                dragMoved = false;
                syncBounds();
                return true;
            }
            if (isLeft && hit(mx, my, clearX, y + 3, 29, 13)) {
                PunishmentHistoryStore.clear();
                selectedIndex = 0;
                syncBounds();
                return true;
            }
            if (hit(mx, my, scaleX, y + 3, 27, 13)) {
                Data d = AdminPresets.get();
                d.phHudScale = nextScale(isRight ? -1 : 1);
                AdminPresets.save();
                syncBounds();
                return true;
            }
            if (isLeft && hit(mx, my, bookX, y + 3, 46, 13)) {
                Data d = AdminPresets.get();
                d.phBookTakeover = !d.phBookTakeover;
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
        int tabW = (w - 8) / 5;
        if (my >= tabY && my < tabY + TAB_H) {
            int idx = (int) ((mx - (x + 4)) / tabW);
            if (idx >= 0 && idx < 5) {
                filterMode = idx;
                scrollOffset = 0;
                selectedIndex = 0;
                syncBounds();
            }
            return true;
        }

        // Row selection
        int listY = tabY + TAB_H + 1 + COL_H + 1;
        int footerY = y + h - FOOTER_H - 2;
        List<Entry> entries = filteredEntries();
        if (my >= listY && my < footerY) {
            int idx = scrollOffset + (int) ((my - listY) / ROW_H);
            if (idx >= 0 && idx < entries.size()) {
                selectedIndex = idx;
            }
            return true;
        }

        // Bottom action bar
        Snapshot snap = PunishmentHistoryStore.snapshot();
        Entry sel = (!entries.isEmpty() && selectedIndex >= 0 && selectedIndex < entries.size())
                ? entries.get(selectedIndex) : null;
        String target = !snap.target().isBlank() ? snap.target() : (sel != null ? sel.target() : "");
        if (my >= footerY) {
            int bx = x + 5;
            int availW = w - 18;
            int gap = 3;
            int revW = (int) (availW * 0.21);
            int tpoW = (int) (availW * 0.15);
            int altsW = (int) (availW * 0.15);
            int ipW = (int) (availW * 0.14);
            int copyW = (int) (availW * 0.16);
            int txtW = availW - revW - tpoW - altsW - ipW - copyW - gap * 5;
            Minecraft mc = Minecraft.getInstance();

            if (sel != null && hit(mx, my, bx, footerY, revW, FOOTER_H)) {
                ChatPrefill.prefill(mc, "ph revoke " + sel.number());
                return true;
            }
            bx += revW + gap;
            if (!target.isBlank() && hit(mx, my, bx, footerY, tpoW, FOOTER_H)) {
                if (mc.getConnection() != null) mc.getConnection().sendCommand("tpo " + target);
                return true;
            }
            bx += tpoW + gap;
            if (!target.isBlank() && hit(mx, my, bx, footerY, altsW, FOOTER_H)) {
                SmartPhLookup.runAlts(target);
                return true;
            }
            bx += altsW + gap;
            if (!target.isBlank() && hit(mx, my, bx, footerY, ipW, FOOTER_H)) {
                IpLookupService.lookupPlayerOrIp(target);
                return true;
            }
            bx += ipW + gap;
            if (sel != null && hit(mx, my, bx, footerY, copyW, FOOTER_H)) {
                String summary = "#" + sel.number() + " " + sel.type() + " on " + sel.target()
                        + " by " + sel.actor() + " (" + sel.appliedRaw() + ", " + sel.expiresRaw() + "): " + sel.reason();
                mc.keyboardHandler.setClipboard(summary);
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.literal("Copied punishment record").withStyle(ChatFormatting.AQUA));
                }
                return true;
            }
            bx += copyW + gap;
            if (!snap.entries().isEmpty() && hit(mx, my, bx, footerY, txtW, FOOTER_H)) {
                String report = PunishmentHistoryStore.formatExportText();
                if (!report.isEmpty()) {
                    mc.keyboardHandler.setClipboard(report);
                }
                Path exported = PunishmentHistoryStore.exportToTxt();
                if (exported != null && mc.player != null) {
                    String abs = exported.toAbsolutePath().toString();
                    mc.player.sendOverlayMessage(Component.literal("Copied PH & saved " + exported.getFileName()).withStyle(ChatFormatting.GREEN));
                    mc.player.sendSystemMessage(
                            Component.literal("[PH Export] ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
                                    .append(Component.literal("Saved " + exported.getFileName() + " ").withStyle(ChatFormatting.GRAY))
                                    .append(Component.literal("[Open File]").withStyle(s -> s
                                            .withColor(ChatFormatting.GREEN)
                                            .withUnderlined(true)
                                            .withClickEvent(new ClickEvent.OpenFile(abs))
                                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(abs)))))
                                    .append(Component.literal(" "))
                                    .append(Component.literal("[Copy Path]").withStyle(s -> s
                                            .withColor(ChatFormatting.AQUA)
                                            .withUnderlined(true)
                                            .withClickEvent(new ClickEvent.CopyToClipboard(abs))
                                            .withHoverEvent(new HoverEvent.ShowText(Component.literal("Copy file path")))))
                    );
                } else if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.literal("Failed to export .txt").withStyle(ChatFormatting.RED));
                }
                return true;
            }
        }
        return true;
    }

    private void updateActiveDrag(int mouseX, int mouseY) {
        if (resizing) {
            float s = uiScale();
            int dw = Math.round((float) (mouseX - resizeStartX) / s);
            Data d = AdminPresets.get();
            d.phHudW = Math.clamp(resizeStartW + dw, MIN_W, MAX_W);
            syncBounds();
            return;
        }
        if (dragging) {
            if (Math.abs(mouseX - dragStartX) > 3 || Math.abs(mouseY - dragStartY) > 3) {
                dragMoved = true;
            }
            if (dragMoved) {
                setPosition(mouseX - dragOffX, mouseY - dragOffY);
                syncBounds();
            }
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging && !resizing) return false;
        updateActiveDrag((int) event.x(), (int) event.y());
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
        if (dragMoved) {
            Data d = AdminPresets.get();
            d.phHudX = getX();
            d.phHudY = getY();
            AdminPresets.save();
        } else if (!isExpanded()) {
            setExpanded(true);
            syncBounds();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (!isExpanded() || !isMouseOver(mx, my)) return false;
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
