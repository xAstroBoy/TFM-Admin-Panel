package tfmadminpanel.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.AdminPresets.Data;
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
 * Compact, CoreProtect-GUI-styled SignSpy & BookSpy extractor dock.
 * - Collapsed: 26x26 rounded Oak Sign icon square with unread/flagged badge.
 * - Expanded: crisp 18px single-line table (Player | Text | When), auto-sized height,
 *   whole-window scale (65%-100%), corner resize, and bottom action bar (View | TPO | PH | IP | Copy).
 * - Thumbtack pin: keeps the dock drawn (display only) on the HUD after chat is closed.
 */
public final class SignBookOverlay extends CompatWidget {
    private static final int COMPACT_SIZE = 26;
    private static final int MIN_H = 95;
    private static final int MIN_W = 248;
    private static final int MAX_W = 440;
    private static final int HEADER_H = 19;
    private static final int TAB_H = 15;
    private static final int COL_H = 13;
    private static final int ROW_H = 18;
    private static final int FOOTER_H = 22;
    private static final float[] SCALES = {0.65F, 0.75F, 0.85F, 1.0F};

    private static final ItemStack SIGN_ICON = new ItemStack(Items.OAK_SIGN);
    private static final ItemStack BOOK_ICON = new ItemStack(Items.WRITABLE_BOOK);

    private static int filterMode = 0; // 0=All, 1=Signs, 2=Books, 3=Flagged
    private static int scrollOffset = 0;
    private static int selectedIndex = 0;

    private final int screenW;
    private final int screenH;
    private boolean dragging;
    private boolean dragMoved;
    private boolean resizing;
    private int dragOffX, dragOffY, dragStartX, dragStartY;
    private int resizeStartX, resizeStartW, resizeStartY, resizeStartH;

    /** Helper subclass of Screen solely to invoke protected Screen.defaultHandleGameClickEvent. */
    private static final class ClickRunner extends Screen {
        private ClickRunner() {
            super(Component.empty());
        }

        static void run(ClickEvent ce) {
            if (ce == null) return;
            Minecraft mc = Minecraft.getInstance();
            Screen.defaultHandleGameClickEvent(ce, mc, mc.gui.screen());
        }
    }

    public SignBookOverlay(int screenW, int screenH) {
        super(0, 0, COMPACT_SIZE, COMPACT_SIZE, Component.literal("Sign/Book Spy"));
        this.screenW = screenW;
        this.screenH = screenH;
        Data d = AdminPresets.get();
        if (d.signBookW < MIN_W) d.signBookW = 310;
        int x = d.signBookX < 0 ? (screenW - COMPACT_SIZE - 36) : d.signBookX;
        int y = d.signBookY < 0 ? 6 : d.signBookY;
        setPosition(x, y);
        syncBounds();
    }

    public boolean isDraggingOrResizing() {
        return dragging || resizing;
    }

    /** Saved in the config so the panel stays open (or closed) after a rejoin or restart. */
    private static boolean isExpanded() {
        return AdminPresets.get().signBookExpanded;
    }

    private static void setExpanded(boolean open) {
        if (AdminPresets.get().signBookExpanded == open) return;
        AdminPresets.get().signBookExpanded = open;
        AdminPresets.save();
    }

    private static float uiScale() {
        if (!isExpanded()) return 1.0F;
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

    private int textColWidth(int w) {
        return Math.max(30, (w - 44) - 100 - 6);
    }

    private static List<String> wrapText(Font font, String text, int firstLineW, int contLineW, int maxLines) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        String rem = text;
        for (int line = 0; line < maxLines && !rem.isEmpty(); line++) {
            int maxW = (line == 0) ? firstLineW : contLineW;
            if (font.width(rem) <= maxW) {
                out.add(rem);
                rem = "";
                break;
            }
            String fit = font.plainSubstrByWidth(rem, maxW);
            if (fit.isEmpty()) {
                fit = rem.substring(0, 1);
            }
            // Prefer breaking on a space if not on the last allowed line
            if (line < maxLines - 1 && fit.length() < rem.length()) {
                int sp = fit.lastIndexOf(' ');
                if (sp > fit.length() / 3) {
                    fit = fit.substring(0, sp);
                }
            }
            if (line == maxLines - 1 && fit.length() < rem.length()) {
                String ell = font.plainSubstrByWidth(fit, Math.max(8, maxW - font.width("...")));
                out.add(ell + "...");
                break;
            }
            out.add(fit.trim());
            rem = rem.substring(Math.min(rem.length(), fit.length())).trim();
        }
        return out;
    }

    private List<String> entryLines(Font font, Entry e, int w) {
        String txt = (e.flagged && e.flagReason != null) ? ("[" + e.flagReason + "] " + e.summary) : e.summary;
        int firstW = textColWidth(w);
        int contW = Math.max(60, w - 30);
        return wrapText(font, txt, firstW, contW, Integer.MAX_VALUE);
    }

    private int rowHeight(Font font, Entry e, int w) {
        int lines = entryLines(font, e, w).size();
        return ROW_H + Math.max(0, lines - 1) * 10;
    }

    /** Whatever height the corner was dragged to, even if the entries don't fill it. */
    private int desiredExpandedHeight() {
        return Math.max(MIN_H, AdminPresets.get().signBookH);
    }

    private void syncBounds() {
        Data d = AdminPresets.get();
        int lw = isExpanded() ? Math.clamp(d.signBookW, MIN_W, Math.min(MAX_W, Math.max(MIN_W, screenW - 8))) : COMPACT_SIZE;
        int lh = isExpanded() ? Math.min(desiredExpandedHeight(), Math.max(90, screenH - 42)) : COMPACT_SIZE;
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

    /** If the open panel can be seen right now: in chat, or pinned while no other screen is open. */
    public static boolean isOnScreen() {
        Data d = AdminPresets.get();
        if (!d.signBookOverlayEnabled || !isExpanded()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof ChatScreen) return true;
        return d.signBookPinned && mc.gui.screen() == null && !mc.gui.hud.isHidden();
    }

    /** Draws the pinned dock on the HUD. The open ChatScreen draws its own interactive copy. */
    public static void renderPinned(GuiGraphicsExtractor g) {
        Data d = AdminPresets.get();
        if (!d.signBookPinned || !d.signBookOverlayEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() instanceof ChatScreen) return;
        if (mc.gui.hud.isHidden()) return; // respect the Hide GUI key (F1 or rebound)
        new SignBookOverlay(g.guiWidth(), g.guiHeight()).extractOverlay(g, -99999, -99999, 0.0F);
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

        if (!isExpanded()) {
            int unread = SignBookSpyStore.unreadCount();
            int flagged = SignBookSpyStore.unreadFlaggedCount();
            boolean hov = effMouseX >= x && effMouseX < x + COMPACT_SIZE && effMouseY >= y && effMouseY < y + COMPACT_SIZE;

            int bg = flagged > 0 ? 0xEB2D1418 : (hov ? 0xEB22262E : 0xDE16191F);
            int border = flagged > 0 ? 0xFFE05260 : (unread > 0 ? 0xFFE6A23C : (hov ? 0xFF4A5568 : 0xFF2D333D));
            fillRounded(g, x, y, x + COMPACT_SIZE, y + COMPACT_SIZE, 4, bg);
            drawRoundedBorder(g, x, y, COMPACT_SIZE, COMPACT_SIZE, border);
            g.fakeItem(SIGN_ICON, x + 5, y + 5);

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
                tip.add(Component.literal("Sign & Book Spy (" + SignBookSpyStore.snapshot().size() + ")")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                tip.add(Component.literal("Click to open · Drag to move").withStyle(ChatFormatting.GRAY));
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

        SignBookSpyStore.markRead();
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

        List<Entry> all = SignBookSpyStore.snapshot();
        g.text(font, "Sign/Book", x + 6, y + 5, 0xFFF0F4F8, false);
        g.text(font, "· " + all.size(), x + 6 + font.width("Sign/Book") + 4, y + 5, 0xFF8B95A5, false);

        boolean hideOn = AdminPresets.get().hideSignBookInChat;
        String scaleStr = Math.round(s * 100) + "%";
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int hideX = scaleX - 49;
        int pinX = hideX - 16;
        boolean pinned = AdminPresets.get().signBookPinned;
        drawPillBtn(g, font, pinX, y + 3, 13, 13, "", pinned ? 0xFF6B4A16 : 0xFF2B313B, mx, my);
        drawThumbtack(g, pinX, y + 3, pinned);
        if (hit(mx, my, pinX, y + 3, 13, 13)) {
            hoverTooltip = List.of(Component.literal(pinned ? "Unpin" : "Pin: stays on screen when chat is closed"));
        }
        drawPillBtn(g, font, hideX, y + 3, 46, 13, hideOn ? "Hide:ON" : "Hide:OFF",
                hideOn ? 0xFF1E523E : 0xFF2B313B, mx, my);
        if (hit(mx, my, hideX, y + 3, 46, 13)) {
            hoverTooltip = List.of(Component.literal(hideOn ? "Signs and books stay out of chat while this panel is open"
                    : "Signs and books also show in chat"), Component.literal("Always saved in config/tfmadminpanel/signspy").withStyle(ChatFormatting.GRAY));
        }
        drawPillBtn(g, font, scaleX, y + 3, 27, 13, scaleStr, 0xFF282E38, mx, my);
        drawPillBtn(g, font, clearX, y + 3, 29, 13, "Clear", 0xFF3E242A, mx, my);
        drawPillBtn(g, font, collapseX, y + 3, 13, 13, "-", 0xFF2B313B, mx, my);

        // Filter tabs (CoreProtect style)
        int tabY = y + HEADER_H + 1;
        int flagCount = 0;
        for (Entry e : all) if (e.flagged) flagCount++;
        String[] filters = {"All (" + all.size() + ")", "Signs", "Books", flagCount > 0 ? ("Flag (" + flagCount + ")") : "Flagged"};
        int tabW = (w - 8) / 4;
        for (int i = 0; i < 4; i++) {
            int tx = x + 4 + i * tabW;
            boolean active = (filterMode == i);
            boolean thov = hit(mx, my, tx, tabY, tabW - 2, TAB_H);
            if (active) {
                g.fill(tx, tabY, tx + tabW - 2, tabY + TAB_H, 0x26FFFFFF);
                g.fill(tx + 2, tabY + TAB_H - 2, tx + tabW - 4, tabY + TAB_H, i == 3 ? 0xFFE05260 : 0xFF4BA3E3);
            } else if (thov) {
                g.fill(tx, tabY, tx + tabW - 2, tabY + TAB_H, 0x16FFFFFF);
            }
            int col = active ? 0xFFF2F5FA : (i == 3 && flagCount > 0 ? 0xFFFF7A85 : (thov ? 0xFFD2DBE6 : 0xFF8C97A8));
            int tw = font.width(filters[i]);
            g.text(font, filters[i], tx + (tabW - 2 - tw) / 2, tabY + 3, col, false);
        }

        // Column header (Player | Text | When)
        int colY = tabY + TAB_H + 1;
        int playerColX = x + 22;
        int textColX = x + 100;
        int timeColX = x + w - 44;
        g.text(font, "Player", playerColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "Text", textColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "When", timeColX, colY + 2, 0xFF8D98A8, false);
        g.fill(x + 4, colY + COL_H - 1, x + w - 4, colY + COL_H, 0xFF252A34);

        // Compact 18px single-line rows
        int listY = colY + COL_H + 1;
        List<Entry> entries = filteredEntries();
        if (selectedIndex >= entries.size()) selectedIndex = Math.max(0, entries.size() - 1);
        // Rows vary in height, so find the first index from which the rest of the list fits.
        int room = Math.min(Math.max(MIN_H, AdminPresets.get().signBookH), Math.max(90, screenH - 42)) - (HEADER_H + TAB_H + COL_H + FOOTER_H + 8);
        int maxScroll = Math.max(0, entries.size() - 1);
        for (int used = 0, i = entries.size() - 1; i >= 0; i--) {
            used += rowHeight(font, entries.get(i), w);
            if (used > room) break;
            maxScroll = i;
        }
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
        if (scrollOffset < 0) scrollOffset = 0;

        int footerY = y + h - FOOTER_H - 2;

        if (entries.isEmpty()) {
            g.text(font, "No sign or book edits yet.", x + 8, listY + 4, 0xFF7A8596, false);
        } else {
            int ry = listY;
            g.enableScissor(x + 1, listY, x + w - 1, footerY - 1);
            for (int i = scrollOffset; i < entries.size(); i++) {
                Entry e = entries.get(i);
                List<String> lines = entryLines(font, e, w);
                int rh = ROW_H + Math.max(0, lines.size() - 1) * 10;
                if (ry + rh > footerY && ry > listY) break;
                boolean sel = (i == selectedIndex);
                boolean rowHov = hit(mx, my, x + 4, ry, w - 8, rh);
                int rowBg = sel ? 0xFF243448
                        : (e.flagged ? (rowHov ? 0xFF3A1A22 : 0xFF28141A)
                        : (rowHov ? 0xFF222730 : ((i % 2 == 0) ? 0xFF181B22 : 0xFF14171D)));
                g.fill(x + 4, ry, x + w - 4, ry + rh - 1, rowBg);
                if (sel) {
                    g.fill(x + 4, ry, x + 6, ry + rh - 1, 0xFF4BA3E3);
                } else if (e.flagged) {
                    g.fill(x + 4, ry, x + 6, ry + rh - 1, 0xFFE05260);
                }

                // Item icon (Oak Sign / Book)
                g.fakeItem(e.kind == Kind.SIGN ? SIGN_ICON : BOOK_ICON, x + 6, ry + 1);

                // Player (with xN)
                String pLabel = e.editCount > 1 ? (e.player + " x" + e.editCount) : e.player;
                g.text(font, font.plainSubstrByWidth(pLabel, textColX - playerColX - 4),
                        playerColX, ry + 5, e.flagged ? 0xFFFF8892 : 0xFFF0F4F8, false);

                // Text summary (wraps to next lines cleanly when window is narrow)
                int txtCol = e.flagged ? 0xFFFFCCD2 : 0xFFE2B96F;
                if (!lines.isEmpty()) {
                    g.text(font, lines.get(0), textColX, ry + 5, txtCol, false);
                }
                for (int li = 1; li < lines.size(); li++) {
                    g.text(font, lines.get(li), playerColX, ry + 5 + li * 10, txtCol, false);
                }

                // Time
                g.text(font, e.time, timeColX, ry + 5, 0xFF8C97A8, false);

                if (rowHov) {
                    hoverTooltip = buildTooltip(e);
                }
                ry += rh;
            }
            g.disableScissor();
        }

        // Bottom action bar (CoreProtect style) for selected entry: View | TPO | PH | IP | Copy
        g.fill(x + 4, footerY - 1, x + w - 4, footerY, 0xFF252A34);
        Entry sel = (!entries.isEmpty() && selectedIndex >= 0 && selectedIndex < entries.size())
                ? entries.get(selectedIndex) : null;
        int btnY = footerY + 3;
        int btnH = 15;
        int bx = x + 5;
        int availW = w - 10;
        int gap = 3;
        int viewW = (int) (availW * 0.23);
        int tpoW = (int) (availW * 0.13);
        int phW = (int) (availW * 0.10);
        int ipW = (int) (availW * 0.10);
        int copyW = (int) (availW * 0.14);
        int copyAllW = availW - viewW - tpoW - phW - ipW - copyW - gap * 5;

        boolean hasView = sel != null && !sel.actions.isEmpty();
        String viewLbl = hasView ? sel.actions.getLast().label() : "View";
        if (viewLbl.length() > 9) viewLbl = viewLbl.substring(0, 9);
        drawPillBtn(g, font, bx, btnY, viewW, btnH, viewLbl, hasView ? 0xFF24527A : 0xFF232730, mx, my);
        bx += viewW + gap;
        drawPillBtn(g, font, bx, btnY, tpoW, btnH, "TPO", sel != null ? 0xFF1F543D : 0xFF232730, mx, my);
        bx += tpoW + gap;
        drawPillBtn(g, font, bx, btnY, phW, btnH, "PH", sel != null ? 0xFF2D3958 : 0xFF232730, mx, my);
        bx += phW + gap;
        drawPillBtn(g, font, bx, btnY, ipW, btnH, "IP", sel != null ? 0xFF1E4454 : 0xFF232730, mx, my);
        bx += ipW + gap;
        drawPillBtn(g, font, bx, btnY, copyW, btnH, "Copy", sel != null ? 0xFF2D333E : 0xFF232730, mx, my);
        bx += copyW + gap;
        drawPillBtn(g, font, bx, btnY, copyAllW, btnH, "Copy all", sel != null ? 0xFF2D333E : 0xFF232730, mx, my);
        if (sel != null && hit(mx, my, bx, btnY, copyAllW, btnH)) {
            hoverTooltip = List.of(Component.literal("Copies everything in this tab, oldest first"));
        }

        // Resize grip in bottom-right corner
        g.fill(x + w - 8, y + h - 3, x + w - 2, y + h - 2, 0xFF4F5A6B);
        g.fill(x + w - 5, y + h - 6, x + w - 2, y + h - 5, 0xFF4F5A6B);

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
            lines.add(Component.literal("Red Flag: " + e.flagReason).withStyle(ChatFormatting.RED));
            for (String why : e.flagDetail) lines.add(Component.literal("  " + why).withStyle(ChatFormatting.YELLOW));
        }
        lines.add(Component.literal(e.summary).withStyle(ChatFormatting.WHITE));
        if (e.history.size() > 1) {
            lines.add(Component.literal("Edits (" + e.editCount + "):").withStyle(ChatFormatting.AQUA));
            for (String h : e.history) {
                lines.add(Component.literal("  " + h).withStyle(ChatFormatting.GRAY));
            }
        }
        if (!e.actions.isEmpty()) {
            lines.add(Component.literal("Click View (or double-click row) to open full sign/book")
                    .withStyle(ChatFormatting.GREEN));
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

        // Bottom-right resize grip
        if (isLeft && hit(mx, my, x + w - 12, y + h - 12, 12, 12)) {
            resizing = true;
            resizeStartX = (int) smx;
            resizeStartW = w;
            resizeStartY = (int) smy;
            resizeStartH = h;
            return true;
        }

        // Header bar
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int hideX = scaleX - 49;
        if (my >= y && my < y + HEADER_H) {
            if (isLeft && hit(mx, my, hideX - 16, y + 3, 13, 13)) {
                Data d = AdminPresets.get();
                d.signBookPinned = !d.signBookPinned;
                AdminPresets.save();
                return true;
            }
            if (isLeft && hit(mx, my, collapseX, y + 3, 13, 13)) {
                setExpanded(false);
                dragging = false;
                resizing = false;
                dragMoved = false;
                syncBounds();
                return true;
            }
            if (isLeft && hit(mx, my, clearX, y + 3, 29, 13)) {
                SignBookSpyStore.clear();
                selectedIndex = 0;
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
            // Dragging anywhere else on the header bar moves the window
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
                selectedIndex = 0;
                syncBounds();
            }
            return true;
        }

        // Row selection (+ double-click triggers View)
        int listY = tabY + TAB_H + 1 + COL_H + 1;
        int footerY = y + h - FOOTER_H - 2;
        List<Entry> entries = filteredEntries();
        if (my >= listY && my < footerY) {
            Font font = Minecraft.getInstance().font;
            int ry = listY;
            for (int i = scrollOffset; i < entries.size(); i++) {
                Entry e = entries.get(i);
                int rh = rowHeight(font, e, w);
                if (ry + rh > footerY && ry > listY) break;
                if (my >= ry && my < ry + rh) {
                    boolean wasSelected = (selectedIndex == i);
                    selectedIndex = i;
                    if ((doubleClick || wasSelected) && !e.actions.isEmpty()) {
                        ClickRunner.run(e.actions.getLast().clickEvent());
                    }
                    break;
                }
                ry += rh;
            }
            return true;
        }

        // Bottom action bar
        Entry sel = (!entries.isEmpty() && selectedIndex >= 0 && selectedIndex < entries.size())
                ? entries.get(selectedIndex) : null;
        if (sel != null && my >= footerY) {
            int bx = x + 5;
            int availW = w - 10;
            int gap = 3;
            int viewW = (int) (availW * 0.23);
            int tpoW = (int) (availW * 0.13);
            int phW = (int) (availW * 0.10);
            int ipW = (int) (availW * 0.10);
            int copyW = (int) (availW * 0.14);
            int copyAllW = availW - viewW - tpoW - phW - ipW - copyW - gap * 5;
            Minecraft mc = Minecraft.getInstance();

            if (hit(mx, my, bx, footerY, viewW, FOOTER_H)) {
                if (!sel.actions.isEmpty()) {
                    ClickRunner.run(sel.actions.getLast().clickEvent());
                }
                return true;
            }
            bx += viewW + gap;
            if (hit(mx, my, bx, footerY, tpoW, FOOTER_H)) {
                if (mc.getConnection() != null) mc.getConnection().sendCommand("tpo " + sel.player);
                return true;
            }
            bx += tpoW + gap;
            if (hit(mx, my, bx, footerY, phW, FOOTER_H)) {
                SmartPhLookup.run(sel.player);
                return true;
            }
            bx += phW + gap;
            if (hit(mx, my, bx, footerY, ipW, FOOTER_H)) {
                IpLookupService.lookupPlayerOrIp(sel.player);
                return true;
            }
            bx += ipW + gap;
            if (hit(mx, my, bx, footerY, copyW, FOOTER_H)) {
                mc.keyboardHandler.setClipboard(sel.player + ": " + sel.summary);
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.literal("Copied sign/book text").withStyle(ChatFormatting.AQUA));
                }
                return true;
            }
            bx += copyW + gap;
            if (hit(mx, my, bx, footerY, copyAllW, FOOTER_H)) {
                StringBuilder all = new StringBuilder();
                for (Entry e : entries.reversed()) {
                    all.append('[').append(e.time).append("] ");
                    if (e.kind == Kind.BOOK) all.append("[BOOK] ");
                    if (e.flagged) all.append('[').append(e.flagReason).append("] ");
                    all.append(e.player).append(e.editCount > 1 ? " x" + e.editCount : "").append(": ").append(e.summary).append('\n');
                }
                mc.keyboardHandler.setClipboard(all.toString());
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.literal("Copied " + entries.size() + " signs/books").withStyle(ChatFormatting.AQUA));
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
            d.signBookW = Math.clamp(resizeStartW + dw, MIN_W, MAX_W);
            int dh = Math.round((float) (mouseY - resizeStartY) / s);
            // Ignore tiny wobble so a sideways drag doesn't change the height.
            if (Math.abs(dh) > 3) d.signBookH = Math.clamp(resizeStartH + dh, MIN_H, Math.max(MIN_H, screenH - 42));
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
            d.signBookX = getX();
            d.signBookY = getY();
            AdminPresets.save();
        } else if (!isExpanded()) {
            setExpanded(true);
            SignBookSpyStore.markRead();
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

    /** 13x13 pixel-art thumbtack: flat cap, neck, collar and needle. */
    private static void drawThumbtack(GuiGraphicsExtractor g, int x, int y, boolean pinned) {
        int c = pinned ? 0xFFFFC857 : 0xFFAAB4C4;
        g.fill(x + 3, y + 2, x + 10, y + 4, c);
        g.fill(x + 4, y + 4, x + 9, y + 6, c);
        g.fill(x + 2, y + 6, x + 11, y + 8, c);
        g.fill(x + 6, y + 8, x + 7, y + 11, c);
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
