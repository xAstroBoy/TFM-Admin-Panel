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
import tfmadminpanel.AdminPresets;
import tfmadminpanel.AdminPresets.Data;
import tfmadminpanel.IpLookupService;
import tfmadminpanel.SignBookSpyStore;
import tfmadminpanel.SignBookSpyStore.Entry;
import tfmadminpanel.SignBookSpyStore.Kind;
import tfmadminpanel.SignBookViews;
import tfmadminpanel.SmartPhLookup;
import tfmadminpanel.Translator;
import tfmadminpanel.compat.CompatWidget;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact, CoreProtect-GUI-styled SignSpy & BookSpy extractor dock.
 * - Collapsed: 26x26 rounded Oak Sign icon square with unread/flagged badge.
 * - Expanded: crisp 18px single-line table (Player | Text | When), auto-sized height,
 *   whole-window scale (any size), corner resize, and bottom action bar (View | Edit | Translate | TPO | PH | IP | Copy).
 * - Thumbtack pin: keeps the dock drawn (display only) on the HUD after chat is closed.
 */
public final class SignBookOverlay extends CompatWidget {
    private static final int COMPACT_SIZE = 26;
    private static final int MIN_H = 95;
    private static final int MIN_W = 280;
    private static final int HEADER_H = 19;
    private static final int TAB_H = 15;
    private static final int COL_H = 13;
    private static final int ROW_H = 18;
    private static final int FOOTER_H = 22;
    private static final int BAR_GAP = 3;
    private static final int ACCENT = 0xFFE2A33C;
    /** Translations, so they can't be mistaken for what the player wrote. */
    static final int TRANSLATED = 0xFF8FE3B0;
    private static final int MAX_TRANSLATED_LINES = 6;
    private static final String[] BAR = {"View", "Edit", "Translate", "TPO", "PH", "IP", "Copy", "Copy all"};

    private static final ItemStack SIGN_ICON = new ItemStack(Items.OAK_SIGN);
    private static final ItemStack BOOK_ICON = new ItemStack(Items.WRITABLE_BOOK);

    private static int filterMode = 0; // 0=All, 1=Signs, 2=Books, 3=Flagged
    private static final SteadyList<Entry> LIST = new SteadyList<>();

    private final int screenW;
    private final int screenH;
    private boolean dragging;
    private boolean dragMoved;
    private boolean resizing;
    private int dragOffX, dragOffY, dragStartX, dragStartY;
    private int resizeStartX, resizeStartW, resizeStartY, resizeStartH;
    private float resizeStartScale;

    private static void open(Entry e) {
        SignBookViews.open(e, e.actions.isEmpty() ? null : e.actions.getLast());
    }

    private static void edit(Entry e) {
        Minecraft mc = Minecraft.getInstance();
        SignScreen screen = new SignScreen(mc.gui.screen(), e, e.actions.isEmpty() ? null : e.actions.getLast());
        mc.gui.setScreen(screen);
        screen.edit();
    }

    /** Every button as wide as its label, with the room that's left shared out evenly. */
    private static int[] barWidths(int w) {
        Font font = Minecraft.getInstance().font;
        int[] widths = new int[BAR.length];
        int spare = w - 10 - (BAR.length - 1) * BAR_GAP;
        for (int i = 0; i < BAR.length; i++) {
            widths[i] = font.width(BAR[i]);
            spare -= widths[i];
        }
        for (int i = 0; i < BAR.length; i++) {
            int share = spare / (BAR.length - i);
            widths[i] += share;
            spare -= share;
        }
        return widths;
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
        return BoxLook.limit(s <= 0 ? 0.85F : s);
    }

    private static float nextScale(int delta) {
        return BoxLook.nextScale(uiScale(), delta);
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

    static List<String> wrapText(Font font, String text, int firstLineW, int contLineW, int maxLines) {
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

    /** What the translator said, below the text. */
    private static List<String> translationLines(Font font, Entry e, int w) {
        return e.translation == null ? List.of() : wrapText(font, e.translation.text(), w - 30, w - 30, MAX_TRANSLATED_LINES);
    }

    private int rowHeight(Font font, Entry e, int w) {
        int lines = entryLines(font, e, w).size() + translationLines(font, e, w).size();
        return ROW_H + Math.max(0, lines - 1) * 10;
    }

    /** Whatever height the corner was dragged to, even if the entries don't fill it. */
    private int desiredExpandedHeight() {
        return Math.max(MIN_H, AdminPresets.get().signBookH);
    }

    private void syncBounds() {
        Data d = AdminPresets.get();
        int lw = isExpanded() ? Math.clamp(d.signBookW, MIN_W, Math.max(MIN_W, Math.round((screenW - 8) / uiScale()))) : COMPACT_SIZE;
        int lh = isExpanded() ? Math.min(desiredExpandedHeight(), Math.max(90, Math.round((screenH - 42) / uiScale()))) : COMPACT_SIZE;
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

            BoxLook.tile(g, x, y, COMPACT_SIZE, SIGN_ICON, ACCENT, hov, flagged > 0);
            if (unread > 0 || flagged > 0) {
                String badge = flagged > 0 ? ("!" + flagged) : String.valueOf(Math.min(unread, 99));
                BoxLook.badge(g, font, x, y, COMPACT_SIZE, badge, flagged > 0 ? 0xFFD93848 : 0xFFC47A1E);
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

        BoxLook.panel(g, x, y, w, h, 0);
        BoxLook.header(g, font, x, y, w, HEADER_H, SIGN_ICON, "Sign/Book", ACCENT);
        List<Entry> all = SignBookSpyStore.snapshot();

        boolean hideOn = AdminPresets.get().hideSignBookInChat;
        String scaleStr = Math.round(s * 100) + "%";
        int collapseX = x + w - 16;
        int clearX = collapseX - 31;
        int scaleX = clearX - 29;
        int hideX = scaleX - 49;
        int pinX = hideX - 16;
        boolean pinned = AdminPresets.get().signBookPinned;
        drawPillBtn(g, font, pinX, y + 3, 13, 13, "", pinned ? 0xFF6B4A16 : BoxLook.BASE, mx, my);
        drawThumbtack(g, pinX, y + 3, pinned);
        if (hit(mx, my, pinX, y + 3, 13, 13)) {
            hoverTooltip = List.of(Component.literal(pinned ? "Unpin" : "Pin: stays on screen when chat is closed"));
        }
        drawPillBtn(g, font, hideX, y + 3, 46, 13, hideOn ? "Hide:ON" : "Hide:OFF",
                hideOn ? 0xFF2A6B50 : BoxLook.BASE, mx, my);
        if (hit(mx, my, hideX, y + 3, 46, 13)) {
            hoverTooltip = List.of(Component.literal(hideOn ? "Signs and books stay out of chat while this panel is open"
                    : "Signs and books also show in chat"), Component.literal("Always saved in config/tfmadminpanel/signspy").withStyle(ChatFormatting.GRAY));
        }
        drawPillBtn(g, font, scaleX, y + 3, 27, 13, scaleStr, BoxLook.BASE, mx, my);
        drawPillBtn(g, font, clearX, y + 3, 29, 13, "Clear", BoxLook.RED, mx, my);
        drawPillBtn(g, font, collapseX, y + 3, 13, 13, "-", BoxLook.BASE, mx, my);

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
            BoxLook.tab(g, font, tx, tabY + 1, tabW - 2, TAB_H - 1, filters[i], active, thov,
                    i == 3 ? 0xFFE05260 : ACCENT, !active && i == 3 && flagCount > 0 ? 0xFFFF7A85 : 0);
        }

        // Column header (Player | Text | When)
        int colY = tabY + TAB_H + 1;
        int playerColX = x + 24;
        int textColX = x + 100;
        int timeColX = x + w - 44;
        g.text(font, "Player", playerColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "Text", textColX, colY + 2, 0xFF8D98A8, false);
        g.text(font, "When", timeColX, colY + 2, 0xFF8D98A8, false);
        g.fill(x + 4, colY + COL_H - 1, x + w - 4, colY + COL_H, 0xFF252A34);

        // Compact 18px single-line rows
        int listY = colY + COL_H + 1;
        List<Entry> entries = filteredEntries();
        LIST.anchor(entries, !covered && isMouseOver(mouseX, mouseY));
        Entry sel = LIST.selection(entries);
        // Rows vary in height, so find the first index from which the rest of the list fits.
        int room = Math.min(Math.max(MIN_H, AdminPresets.get().signBookH), Math.max(90, Math.round((screenH - 42) / uiScale()))) - (HEADER_H + TAB_H + COL_H + FOOTER_H + 8);
        int maxScroll = Math.max(0, entries.size() - 1);
        for (int used = 0, i = entries.size() - 1; i >= 0; i--) {
            used += rowHeight(font, entries.get(i), w);
            if (used > room) break;
            maxScroll = i;
        }
        LIST.clamp(entries, maxScroll);

        int footerY = y + h - FOOTER_H - 2;

        if (entries.isEmpty()) {
            g.text(font, "No sign or book edits yet.", x + 8, listY + 4, 0xFF7A8596, false);
        } else {
            int ry = listY;
            g.enableScissor(x + 1, listY, x + w - 1, footerY - 1);
            for (int i = LIST.offset; i < entries.size(); i++) {
                Entry e = entries.get(i);
                List<String> lines = entryLines(font, e, w);
                List<String> translation = translationLines(font, e, w);
                int rh = rowHeight(font, e, w);
                if (ry + rh > footerY && ry > listY) break;
                boolean isSel = e == sel;
                boolean rowHov = my < footerY - 1 && hit(mx, my, x + 4, ry, w - 8, rh);
                int rowBg = isSel ? 0xFF243448
                        : (e.flagged ? (rowHov ? 0xFF3A1A22 : 0xFF28141A)
                        : (rowHov ? 0xFF343C48 : ((i % 2 == 0) ? 0xFF1C2028 : 0xFF14171D)));
                g.fill(x + 4, ry, x + w - 4, ry + rh - 1, rowBg);
                if (isSel) {
                    g.fill(x + 4, ry, x + 6, ry + rh - 1, ACCENT);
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
                for (int li = 0; li < translation.size(); li++) {
                    g.text(font, translation.get(li), playerColX, ry + 5 + (lines.size() + li) * 10, translationColor(e), false);
                }

                // Time
                g.text(font, e.time, timeColX, ry + 5, 0xFF8C97A8, false);

                if (rowHov) {
                    hoverTooltip = buildTooltip(e);
                }
                ry += rh;
            }
            g.disableScissor();
            BoxLook.scrollbar(g, x + w - 3, listY, footerY - listY - 1, 1.0 - maxScroll / (double) entries.size(), LIST.offset, maxScroll, ACCENT);
        }

        // Bottom action bar (CoreProtect style) for the selected entry
        g.fill(x + 4, footerY - 1, x + w - 4, footerY, 0xFF252A34);
        int btnY = footerY + 3;
        int btnH = 15;
        int bx = x + 5;
        int[] widths = barWidths(w);
        boolean sign = sel != null && sel.kind == Kind.SIGN;
        // Translate lights up when the text looks like another language.
        int[] colors = {0xFF2B6293, 0xFF8A5A1E, sel != null && Translator.worthIt(sel) ? 0xFF2F8A5B : BoxLook.BASE,
                0xFF2A6B50, 0xFF54479A, 0xFF28606F, BoxLook.BASE, BoxLook.BASE};
        for (int i = 0; i < BAR.length; i++) {
            boolean on = i == 1 ? sign : sel != null;
            drawPillBtn(g, font, bx, btnY, widths[i], btnH, BAR[i], on ? colors[i] : BoxLook.OFF, mx, my);
            if (sel != null && hit(mx, my, bx, btnY, widths[i], btnH)) {
                if (i == 1) {
                    hoverTooltip = List.of(Component.literal(sign ? "Change the real sign from here, or put a warning on it" : "Only signs can be edited"));
                } else if (i == 2) {
                    hoverTooltip = sel.translation != null ? List.of(Component.literal("Hide the translation"))
                            : List.of(Component.literal("Translate this into your game's language"),
                            Component.literal("Sends the text to mymemory.translated.net, without the player's name").withStyle(ChatFormatting.GRAY));
                } else if (i == 7) {
                    hoverTooltip = List.of(Component.literal("Copies everything in this tab, oldest first"));
                }
            }
            bx += widths[i] + BAR_GAP;
        }

        BoxLook.grip(g, x + w, y + h, resizing ? ACCENT : 0xFF7E8B9D);

        g.pose().popMatrix();

        if (hoverTooltip != null && !hoverTooltip.isEmpty()) {
            g.setComponentTooltipForNextFrame(font, hoverTooltip, mouseX, mouseY);
        }
    }

    static int translationColor(Entry e) {
        return e.translation != null && e.translation.state() == Translator.State.DONE ? TRANSLATED : BoxLook.TEXT_DIM;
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
        if (e.translation != null) {
            for (String line : wrapText(Minecraft.getInstance().font, e.translation.text(), 280, 280, 20)) {
                lines.add(Component.literal(line).withColor(translationColor(e)));
            }
        }
        if (e.history.size() > 1) {
            lines.add(Component.literal("Edits (" + e.editCount + "):").withStyle(ChatFormatting.AQUA));
            for (String h : e.history) {
                lines.add(Component.literal("  " + h).withStyle(ChatFormatting.GRAY));
            }
        }
        lines.add(Component.literal("Click View (or double-click row) to open full sign/book")
                .withStyle(ChatFormatting.GREEN));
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
            resizeStartScale = uiScale();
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
                LIST.reset();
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
                LIST.reset();
                syncBounds();
            }
            return true;
        }

        // Row selection (+ double-click triggers View)
        int listY = tabY + TAB_H + 1 + COL_H + 1;
        int footerY = y + h - FOOTER_H - 2;
        List<Entry> entries = filteredEntries();
        // One may have come in since the last frame.
        LIST.anchor(entries, true);
        Entry sel = LIST.selection(entries);
        if (my >= listY && my < footerY) {
            Font font = Minecraft.getInstance().font;
            int ry = listY;
            for (int i = LIST.offset; i < entries.size(); i++) {
                Entry e = entries.get(i);
                int rh = rowHeight(font, e, w);
                if (ry + rh > footerY && ry > listY) break;
                if (my >= ry && my < ry + rh) {
                    LIST.select(e);
                    if (doubleClick || e == sel) open(e);
                    break;
                }
                ry += rh;
            }
            return true;
        }

        // Bottom action bar
        if (sel != null && my >= footerY) {
            int bx = x + 5;
            int[] widths = barWidths(w);
            for (int i = 0; i < widths.length; i++) {
                if (hit(mx, my, bx, footerY, widths[i], FOOTER_H)) {
                    barClicked(i, sel, entries);
                    break;
                }
                bx += widths[i] + BAR_GAP;
            }
        }
        return true;
    }

    private static void barClicked(int button, Entry sel, List<Entry> entries) {
        Minecraft mc = Minecraft.getInstance();
        switch (button) {
            case 0 -> open(sel);
            case 1 -> {
                if (sel.kind == Kind.SIGN) edit(sel);
            }
            case 2 -> Translator.toggle(sel);
            case 3 -> {
                if (mc.getConnection() != null) mc.getConnection().sendCommand("tpo " + sel.player);
            }
            case 4 -> SmartPhLookup.run(sel.player);
            case 5 -> IpLookupService.lookupPlayerOrIp(sel.player);
            case 6 -> {
                mc.keyboardHandler.setClipboard(sel.player + ": " + sel.summary);
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.literal("Copied sign/book text").withStyle(ChatFormatting.AQUA));
                }
            }
            default -> {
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
            }
        }
    }

    private void updateActiveDrag(int mouseX, int mouseY) {
        if (resizing) {
            Data d = AdminPresets.get();
            // Ignore tiny wobble so a sideways drag doesn't change the height.
            boolean tall = Math.abs(mouseY - resizeStartY) > 3;
            BoxLook.Resized r = BoxLook.resize(resizeStartScale, resizeStartW, resizeStartH,
                    mouseX - resizeStartX, tall ? mouseY - resizeStartY : 0, MIN_W, MIN_H, tall);
            d.signBookScale = r.scale();
            d.signBookW = r.w();
            if (tall) d.signBookH = r.h();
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
        LIST.scroll(filteredEntries(), dy < 0 ? 1 : -1);
        return true;
    }

    /** 13x13 pixel-art thumbtack: flat cap, neck, collar and needle. */
    static void drawThumbtack(GuiGraphicsExtractor g, int x, int y, boolean pinned) {
        int c = pinned ? 0xFFFFC857 : 0xFFAAB4C4;
        g.fill(x + 3, y + 2, x + 10, y + 4, c);
        g.fill(x + 4, y + 4, x + 9, y + 6, c);
        g.fill(x + 2, y + 6, x + 11, y + 8, c);
        g.fill(x + 6, y + 8, x + 7, y + 11, c);
    }

    static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    static void drawPillBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                    String label, int bg, int mx, int my) {
        BoxLook.button(g, font, x, y, w, h, label, bg, hit(mx, my, x, y, w, h));
    }
}
