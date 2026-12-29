package tfmadminpanel.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.AdminPresets.Data;
import tfmadminpanel.AdminPresets.Macro;
import tfmadminpanel.AdminPresets.PolicyReason;
import tfmadminpanel.ChatPrefill;
import tfmadminpanel.IntelStore;
import tfmadminpanel.NameSuggester;
import tfmadminpanel.PunishmentHistoryStore;
import tfmadminpanel.SmartPhLookup;
import tfmadminpanel.TfmCommands;
import tfmadminpanel.TfmCommands.CmdEntry;
import tfmadminpanel.compat.CompatWidget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Draggable floating macro, punishment, spy, all-commands & punishment-history overlay attached to ChatScreen (opens with T).
 * Left-click runs (or prefills chat when in Fill mode); Right-click ALWAYS prefills the chat input box so you can edit or press Enter.
 */
public class ChatMacroOverlay extends CompatWidget {
    private static final int MIN_W = 250;
    private static final int MAX_W = 420;
    private static final int HEADER_H = 19;
    private static final int MIN_H = 150;
    private static final int MAX_H = 380;
    private static final int COMPACT_SIZE = 26;
    private static final float[] SCALES = {0.65F, 0.75F, 0.85F, 1.0F};
    private static final ItemStack COMPACT_ICON = new ItemStack(Items.MACE);
    private static final List<String> CO_TIMES = List.of("10m", "30m", "1h", "6h", "12h", "24h", "7d");
    private static final List<String> CO_RADII = List.of("10", "20", "30", "50", "100", "global");
    private static final List<String> SPY_MODES = List.of("ops", "admins", "all", "off");
    private static final String[] SUB_TABS = {"Macros", "Punish", "Spy", "All", "PH", "Rules", "Intel"};

    private record DropdownEntry(String value, String tag, int tagColor) {
    }

    private record QuickAction(String label, boolean needsPlayer, boolean danger, String key, String script, @Nullable Runnable afterRun) {
        QuickAction(String label, boolean needsPlayer, boolean danger, String key, String script) {
            this(label, needsPlayer, danger, key, script, null);
        }
    }

    private final Screen parentScreen;
    private final int screenW;
    private final int screenH;

    private boolean dragging;
    private boolean dragMoved;
    private boolean resizing;
    private int dragOffX;
    private int dragOffY;
    private int dragStartX;
    private int dragStartY;
    private int resizeStartX;
    private int resizeStartY;
    private int resizeStartW;
    private int resizeStartH;

    private boolean playerDropdownOpen;
    private int playerScroll;

    // 0 = none, 1 = editing target player/IP, 2 = editing custom reason, 3 = editing overlay search
    private int focusedField = 0;
    private static int reasonCategory = 2; // 1=Cat I, 2=Cat II, 3=Cat III, 4=Smite, 0=Saved
    private static int intelMode = 0; // 0=IPs, 1=UUIDs, 2=Cmds, 3=Coords
    private static int allCmdCatIdx = 0;
    private static String spyMode = "ops";
    private static String overlaySearch = "";
    private static int listScroll = 0;
    private int selectedPhIndex = -1;

    private @Nullable String armedKey;
    private long armedUntil;
    private String statusText = "";
    // Command the Fill / Send buttons act on: the last one clicked. Static so it survives reopening chat.
    private static String pickedKey = "tban";
    private int statusColor = 0xFF72D879;
    private long statusUntil;

    public ChatMacroOverlay(Screen parentScreen, int screenW, int screenH) {
        super(0, 0, 286, 274, Component.literal("TFM Macros"));
        this.parentScreen = parentScreen;
        this.screenW = screenW;
        this.screenH = screenH;
        Data data = AdminPresets.get();
        if (data.overlayTab < 0 || data.overlayTab >= SUB_TABS.length) data.overlayTab = 0;
        if (data.overlayW < MIN_W) data.overlayW = 286;
        if (data.overlayH < MIN_H) data.overlayH = 274;
        int w = Math.clamp(data.overlayW, MIN_W, Math.min(MAX_W, Math.max(MIN_W, screenW - 8)));
        int x = data.overlayX < 0 ? (screenW - w - 6) : data.overlayX;
        int y = data.overlayY;
        setPosition(x, y);
        syncBounds();
    }

    private static float uiScale() {
        Data d = AdminPresets.get();
        if (d.overlayCollapsed) return 1.0F;
        float s = d.overlayScale;
        return (s < 0.5F || s > 1.25F) ? 0.85F : s;
    }

    private static float nextScale(int delta) {
        float cur = uiScale();
        int best = 0;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < SCALES.length; i++) {
            float d = Math.abs(SCALES[i] - cur);
            if (d < bestDiff) {
                bestDiff = d;
                best = i;
            }
        }
        return SCALES[Math.floorMod(best + delta, SCALES.length)];
    }

    private double toLocalX(double sx) {
        return getX() + (sx - getX()) / uiScale();
    }

    private double toLocalY(double sy) {
        return getY() + (sy - getY()) / uiScale();
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        float s = uiScale();
        return visible && mouseX >= getX() && mouseX < getX() + getWidth() * s
                && mouseY >= getY() && mouseY < getY() + getHeight() * s;
    }

    private void syncBounds() {
        Data data = AdminPresets.get();
        float s = uiScale();
        int w = data.overlayCollapsed
                ? COMPACT_SIZE
                : Math.clamp(data.overlayW < MIN_W ? 286 : data.overlayW, MIN_W, Math.min(MAX_W, Math.max(MIN_W, Math.round((screenW - 6) / s))));
        int fullH = Math.clamp(data.overlayH < MIN_H ? 274 : data.overlayH, MIN_H, Math.min(MAX_H, Math.max(MIN_H, Math.round((screenH - 26) / s))));
        int h = data.overlayCollapsed ? COMPACT_SIZE : fullH;
        setSize(w, h);
        int sw = Math.round(w * s);
        int sh = Math.round(h * s);
        int cx = Math.clamp(getX(), 2, Math.max(2, screenW - sw - 2));
        int cy = Math.clamp(getY(), 2, Math.max(2, screenH - sh - 20));
        setPosition(cx, cy);
    }

    private void setStatus(String msg, int color) {
        this.statusText = msg;
        this.statusColor = color;
        this.statusUntil = System.currentTimeMillis() + 3200L;
    }

    private List<DropdownEntry> dropdownTargets() {
        Minecraft mc = Minecraft.getInstance();
        List<DropdownEntry> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (mc.getConnection() != null) {
            List<PlayerInfo> online = new ArrayList<>(mc.getConnection().getOnlinePlayers());
            online.sort(Comparator.comparing(p -> p.getProfile().name().toLowerCase(Locale.ROOT)));
            for (PlayerInfo p : online) {
                String n = p.getProfile().name();
                seen.add(n.toLowerCase(Locale.ROOT));
                String ip = IntelStore.ipFor(n);
                out.add(new DropdownEntry(n, ip.isEmpty() ? "" : "IP", 0xFF7CC8FF));
            }
        }
        for (String n : IntelStore.recentPlayers()) {
            if (seen.add(n.toLowerCase(Locale.ROOT))) {
                out.add(new DropdownEntry(n, "OFF", PanelButton.TEXT_MUTED));
            }
        }
        for (String ip : IntelStore.recentIps()) {
            if (seen.add(ip)) {
                out.add(new DropdownEntry(ip, "IP", 0xFF7CC8FF));
            }
        }
        return out;
    }

    private static void setTime(String time) {
        AdminPresets.duration = time;
        // Blank means no time on tempban/noob, but CoreProtect can't go without one.
        AdminPresets.coTime = time.isBlank() ? "1h" : time;
    }

    /** Players and IPs matching what's been typed in the target box. */
    private List<DropdownEntry> visibleTargets() {
        if (playerDropdownOpen) return dropdownTargets();
        String typed = AdminPresets.targetPlayer == null ? "" : AdminPresets.targetPlayer.trim().toLowerCase(Locale.ROOT);
        if (focusedField != 1 || typed.isEmpty()) return List.of();
        List<DropdownEntry> out = new ArrayList<>();
        for (NameSuggester.Match match : NameSuggester.matches(typed, true)) {
            boolean offline = match.note().equals("offline");
            out.add(new DropdownEntry(match.name(), offline ? "OFF" : match.note(), offline ? PanelButton.TEXT_MUTED : 0xFF7CC8FF));
        }
        for (String ip : IntelStore.recentIps()) if (ip.startsWith(typed)) out.add(new DropdownEntry(ip, "IP", 0xFF7CC8FF));
        // Nothing left to pick once the name is complete.
        return out.size() == 1 && out.getFirst().value().equalsIgnoreCase(typed) ? List.of() : out;
    }

    private boolean dropdownShowing() {
        return playerDropdownOpen || !visibleTargets().isEmpty();
    }

    /** Rebuilt on every use so the current -s / rollback toggles are applied. */
    private QuickAction pickedAction() {
        if (pickedKey.startsWith("macro:")) {
            List<Macro> macros = AdminPresets.get().macros;
            int i = Integer.parseInt(pickedKey.substring(6));
            if (i < macros.size()) {
                Macro m = macros.get(i);
                return new QuickAction(m.name == null ? "Macro" : m.name, m.needsPlayer, m.confirm, pickedKey, m.commands);
            }
        } else if (pickedKey.startsWith("allcmd:")) {
            for (CmdEntry e : TfmCommands.filter("", TfmCommands.CATEGORIES.getFirst(), TfmCommands.RANK_FILTERS.getFirst())) {
                if (pickedKey.equals("allcmd:" + e.name())) {
                    return new QuickAction("/" + e.name(), e.usage().contains("{player}"), false, pickedKey, e.usage());
                }
            }
        }
        List<QuickAction> actions = new ArrayList<>(punishActions());
        actions.addAll(spyActions());
        for (QuickAction a : actions) {
            if (a.key().equals(pickedKey)) return a;
        }
        return actions.get(1); // Tempban
    }

    // /gtfo rolls back by itself, so for it the toggle is shown as "-nrb".
    private static String rollbackLabel() {
        if (pickedKey.equals("ban")) return "-nrb:" + (AdminPresets.rollbackFlag ? "OFF" : "ON");
        return "RB:" + (AdminPresets.rollbackFlag ? "ON" : "OFF");
    }

    private static boolean rollbackLit() {
        return pickedKey.equals("ban") != AdminPresets.rollbackFlag;
    }

    private List<QuickAction> punishActions() {
        return List.of(
                new QuickAction("Ban (gtfo)", true, true, "ban", AdminPresets.buildBanCmd()),
                new QuickAction("Tempban", true, true, "tban", AdminPresets.buildTempbanCmd()),
                new QuickAction("Noob", true, true, "noob", AdminPresets.buildNoobCmd()),
                new QuickAction("Kick", true, false, "kick", "kick " + (AdminPresets.silentFlag ? "-s " : "") + "{player} {reason}"),
                new QuickAction("Smite", true, false, "smite", "smite {player} {reason}"),
                new QuickAction("Mute (stfu)", true, false, "stfu", "stfu {player} {reason}"),
                new QuickAction("Warn", true, false, "warn", "warn {player} {reason}"),
                new QuickAction("Unban", true, false, "unban", "unban " + (AdminPresets.silentFlag ? "-s " : "") + "{player}"),
                new QuickAction("Unban -r", true, false, "unbanr", "unban " + (AdminPresets.silentFlag ? "-s " : "") + "-r {player}"),
                new QuickAction("Lockup 24h", true, true, "lockup", "lockup {player}"),
                new QuickAction("Ban IP", true, true, "banip", "banip {player} {reason}"),
                new QuickAction("Ban Name", true, true, "banname", "banname {player} {reason}"),
                new QuickAction("Ban Info", true, false, "baninfo", "baninfo {player}"),
                new QuickAction("Unban IP", true, false, "unbanip", "unbanip {ip}"),
                new QuickAction("Seen", true, false, "seen", "seen {player}"),
                new QuickAction("Alts", true, false, "alts", "alts player {player}"),
                new QuickAction("WhoIs", true, false, "whois", "whois {player}"),
                new QuickAction("OpenInv", true, false, "oi", "openinv {player}"),
                new QuickAction("OpenEnder", true, false, "oe", "openender {player}"),
                new QuickAction("ClearInv", true, false, "ci", "clearinventory {player}"),
                new QuickAction("TPO", true, false, "tpo", "tpo {player}"),
                new QuickAction("TPOHere", true, false, "tpohere", "tpohere {player}"),
                new QuickAction("Undisguise", true, false, "ud", "undisguiseplayer {player}"),
                new QuickAction("WhoHas TNT", false, false, "whohas", "whohas tnt"),
                new QuickAction("Find IP", true, false, "findip", "findip {player}"),
                new QuickAction("Freeze", true, false, "freeze", "freeze {player} on"),
                new QuickAction("Unfreeze", true, false, "unfreeze", "freeze {player} off"),
                new QuickAction("Cage", true, false, "cage", "cage {player}"),
                new QuickAction("Uncage (-s)", true, false, "uncage", "cage -s {player}"),
                new QuickAction("BlockCmd", true, false, "bcmd", "blockcmd {player}"),
                new QuickAction("Deop", true, false, "deop", "deop {player}"),
                new QuickAction("Strike +", true, false, "stadd", "strikes add {player}"),
                new QuickAction("Strike Clr", true, false, "stclr", "strikes clear {player}"),
                new QuickAction("History (PH)", true, false, "ph", "ph {player} 1", () -> {
                    AdminPresets.get().overlayTab = 4;
                    listScroll = 0;
                    selectedPhIndex = -1;
                }),
                new QuickAction("TP Player", true, false, "tp", "tp {player}"),
                new QuickAction("Orbit", true, false, "orbit", "orbit {player}"),
                new QuickAction("Crash", true, true, "crash", "crash {player}"),
                new QuickAction("CO Near", false, false, "conear", "co near"),
                new QuickAction("CO Rollback", true, true, "corb", "co rb u:{player} t:{time} r:{radius}"),
                new QuickAction("CO Restore", true, false, "cors", "co rs u:{player} t:{time} r:{radius}"),
                new QuickAction("CO Lookup", true, false, "col", "co l u:{player} t:{time} r:{radius}"),
                new QuickAction("CO Undo", false, false, "coundo", "co undo")
        );
    }

    private List<QuickAction> spyActions() {
        return List.of(
                new QuickAction("CmdSpy: " + spyMode, false, false, "cspy", "cmdspy " + spyMode),
                new QuickAction("CmdSpy Off", false, false, "cspyo", "cmdspy off"),
                new QuickAction("SignSpy: " + spyMode, false, false, "sspy", "signspy " + spyMode),
                new QuickAction("SignSpy Off", false, false, "sspyo", "signspy off"),
                new QuickAction("BookSpy: " + spyMode, false, false, "bspy", "bookspy " + spyMode),
                new QuickAction("BookSpy Off", false, false, "bspyo", "bookspy off"),
                new QuickAction("PotSpy: " + spyMode, false, false, "pspy", "potionspy " + spyMode),
                new QuickAction("PotSpy Off", false, false, "pspyo", "potionspy off"),
                new QuickAction("AdminChat (/o)", false, false, "ac", "o"),
                new QuickAction("SocialSpy", false, false, "socspy", "socialspy"),
                new QuickAction("Vanish (/v)", false, false, "vanish", "vanish"),
                new QuickAction("CleanChat", false, false, "cc", "cleanchat"),
                new QuickAction("Invis List", false, false, "invis", "invis"),
                new QuickAction("Invis Clear", false, false, "invisc", "invis clear"),
                new QuickAction("Purge All Entities", false, false, "pae", "entitywipe\nmobpurge\naeclear"),
                new QuickAction("EntityWipe", false, false, "ew", "entitywipe"),
                new QuickAction("MobPurge", false, false, "mp", "mobpurge"),
                new QuickAction("AEClear", false, false, "aec", "aeclear"),
                new QuickAction("PurgeAll (TFM)", false, true, "pall", "purgeall"),
                new QuickAction("Cage Purge", false, false, "cpurge", "cage purge")
        );
    }

    private void trigger(String script, boolean needsPlayer, boolean confirm, String key, boolean forcePrefill, boolean allowAutoRun, @Nullable Runnable afterRun) {
        boolean prefill = forcePrefill || (!allowAutoRun && AdminPresets.get().isPrefillMode());
        boolean noName = AdminPresets.targetPlayer == null || AdminPresets.targetPlayer.isBlank();
        if (prefill) {
            String fillKey = "fill:" + key;
            if (noName && AdminPresets.usesTarget(script)
                    && (!fillKey.equals(armedKey) || System.currentTimeMillis() > armedUntil)) {
                armedKey = fillKey;
                armedUntil = System.currentTimeMillis() + 3000L;
                setStatus("Name box is empty! Click again to fill anyway", PanelButton.DANGER);
                return;
            }
            armedKey = null;
            focusedField = 0;
            String filled = ChatPrefill.prefill(Minecraft.getInstance(), script);
            setStatus(filled.isEmpty() ? "Nothing to fill" : ("Filled: " + filled), 0xFF7CC8FF);
            return;
        }
        if ((needsPlayer || AdminPresets.usesTarget(script)) && noName) {
            setStatus("Enter/pick a player first! (Right-click fills chat)", PanelButton.DANGER);
            return;
        }
        if (AdminPresets.missesIp(script)) {
            setStatus("Their IP isn't known yet. Use Find IP first", PanelButton.DANGER);
            return;
        }
        long now = System.currentTimeMillis();
        if (confirm && (!key.equals(armedKey) || now > armedUntil)) {
            armedKey = key;
            armedUntil = now + 3000L;
            setStatus("Click again to confirm! (Right-click fills chat)", PanelButton.DANGER);
            return;
        }
        armedKey = null;
        Minecraft mc = Minecraft.getInstance();
        int n = AdminPresets.run(mc, script, AdminPresets.targetPlayer, AdminPresets.reason,
                AdminPresets.duration, AdminPresets.coTime, AdminPresets.coRadius);
        setStatus(AdminPresets.statusMessage(n).getString(), 0xFF72D879);
        if (afterRun != null) afterRun.run();
    }

    private void trigger(String script, boolean needsPlayer, boolean confirm, String key, boolean forcePrefill, @Nullable Runnable afterRun) {
        trigger(script, needsPlayer, confirm, key, forcePrefill, false, afterRun);
    }

    // ---------------------------------------------------------------- Rendering

    private @Nullable List<String> pendingTip = null;

    @Override
    protected void extractOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        updateActiveDrag(mouseX, mouseY);
        pendingTip = null;
        syncBounds();
        boolean covered = OverlayStack.isCovered(this, mouseX, mouseY);
        if (covered) {
            mouseX = -99999;
            mouseY = -99999;
        }
        Data data = AdminPresets.get();
        Font font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        float s = uiScale();
        int lmx = (int) Math.round(toLocalX(mouseX));
        int lmy = (int) Math.round(toLocalY(mouseY));

        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(s, s);
        g.pose().translate(-x, -y);

        // Native Modern rounded panel chrome
        fillRounded(g, x - 1, y - 1, x + w + 1, y + h + 1, 4, dragging ? PanelButton.ACCENT : 0x2EFFFFFF);
        fillRounded(g, x, y, x + w, y + h, 3, 0xE2161920);
        g.fill(x + 3, y, x + w - 3, y + 1, 0x20FFFFFF);

        if (data.overlayCollapsed) {
            boolean hov = isMouseOver(mouseX, mouseY);
            if (hov) {
                fillRounded(g, x, y, x + w, y + h, 3, 0x1EFFFFFF);
            }
            g.item(COMPACT_ICON, x + (w - 16) / 2, y + (h - 16) / 2);
            if (!data.isPrefillMode()) {
                fillRounded(g, x + w - 7, y + 3, x + w - 3, y + 7, 2, PanelButton.DANGER);
            }
            g.pose().popMatrix();
            if (hov) {
                drawTooltipLines(g, font, List.of(
                        "TFM Macros",
                        data.isPrefillMode() ? "AutoSend: OFF (Safe Fill)" : "AutoSend: ON",
                        "Click to open · Drag to move"), mouseX, mouseY);
            }
            return;
        }

        // Header bar (draggable)
        g.fill(x + 4, y + HEADER_H - 1, x + w - 4, y + HEADER_H, 0x22FFFFFF);
        g.text(font, "TFM Macros", x + 6, y + 5, 0xFFF2F5FA);

        int collapseX = x + w - 17;
        int panelBtnX = collapseX - 36;
        int scaleBtnX = panelBtnX - 30;
        int modeBtnX = scaleBtnX - 74;
        boolean autoSend = !data.isPrefillMode();
        drawMiniBtn(g, font, modeBtnX, y + 2, 72, 14, autoSend ? "Auto: ON" : "Auto: OFF",
                autoSend, autoSend, lmx, lmy);
        if (hit(lmx, lmy, modeBtnX, y + 2, 72, 14)) {
            pendingTip = autoSend
                    ? List.of("AutoSend: ON", "LClick runs commands immediately", "RClick always prefills chat without sending")
                    : List.of("AutoSend: OFF (Safe Fill Mode)", "Clicking any command prefills chat without sending", "Press Enter to send or edit first");
        }
        String scaleLbl = Math.round(s * 100) + "%";
        drawMiniBtn(g, font, scaleBtnX, y + 2, 28, 14, scaleLbl, false, false, lmx, lmy);
        if (hit(lmx, lmy, scaleBtnX, y + 2, 28, 14)) {
            pendingTip = List.of("UI Scale: " + scaleLbl, "LClick: Larger · RClick: Smaller");
        }
        drawMiniBtn(g, font, panelBtnX, y + 2, 34, 14, "Panel", false, false, lmx, lmy);
        if (hit(lmx, lmy, panelBtnX, y + 2, 34, 14)) {
            pendingTip = List.of("Open full TFM Admin Panel");
        }
        drawMiniBtn(g, font, collapseX, y + 2, 15, 14, "−", false, false, lmx, lmy);
        if (hit(lmx, lmy, collapseX, y + 2, 15, 14)) {
            pendingTip = List.of("Collapse to draggable icon square");
        }

        int pad = 5;
        int ix = x + pad;
        int iw = w - pad * 2;
        int cy = y + HEADER_H + 4;

        // Row 1: Editable Target Player/IP + Online dropdown [v] + Duration cycler
        int durW = 58;
        int dropW = 16;
        int targetW = iw - durW - dropW - 4;
        drawInlineBox(g, font, ix, cy, targetW, 15, AdminPresets.targetPlayer, "Player or IP (offline ok)...",
                focusedField == 1, lmx, lmy);
        drawMiniBtn(g, font, ix + targetW + 1, cy, dropW, 15, "v", playerDropdownOpen, false, lmx, lmy);
        if (hit(lmx, lmy, ix + targetW + 1, cy, dropW, 15)) {
            pendingTip = List.of("Target Picker (Online / Recent / Seen IPs)", "RClick clears target");
        }
        drawMiniBtn(g, font, ix + targetW + dropW + 4, cy, durW, 15, "Dur:" + AdminPresets.duration, false, false, lmx, lmy);
        if (hit(lmx, lmy, ix + targetW + dropW + 4, cy, durW, 15)) {
            pendingTip = List.of("Ban / Tempban Duration: " + AdminPresets.duration, "LClick: Next duration", "RClick: Previous duration");
        }
        cy += 18;

        // Row 2: Editable Custom Reason box
        drawInlineBox(g, font, ix, cy, iw, 16, AdminPresets.reason, "Custom reason (click to type)...",
                focusedField == 2, lmx, lmy);
        cy += 19;

        // Row 3: Time box | Rollback toggle | Fill | Send
        QuickAction picked = pickedAction();
        int timeW = 62, rbW = 48;
        int fillX = ix + timeW + rbW + 6;
        int fillW = (ix + iw - fillX - 2) / 2;
        int sendX = fillX + fillW + 2;
        drawInlineBox(g, font, ix, cy, timeW, 15, AdminPresets.duration, "No time", focusedField == 4, lmx, lmy);
        if (hit(lmx, lmy, ix, cy, timeW, 15)) {
            pendingTip = List.of("Time (e.g. 30m, 2h, 7d)", "Tempban & Noob (blank = none), CoreProtect", "Click to type, RClick: clear. GTFO never uses it");
        }
        drawMiniBtn(g, font, ix + timeW + 3, cy, rbW, 15, rollbackLabel(), rollbackLit(), false, lmx, lmy);
        if (hit(lmx, lmy, ix + timeW + 3, cy, rbW, 15)) {
            pendingTip = List.of("Rollback toggle", "Ban (gtfo) rolls back unless -nrb is on");
        }
        boolean sendArmed = ("send:" + picked.key()).equals(armedKey) && System.currentTimeMillis() < armedUntil;
        boolean fillArmed = ("fill:send:" + picked.key()).equals(armedKey) && System.currentTimeMillis() < armedUntil;
        drawMiniBtn(g, font, fillX, cy, fillW, 15, fillArmed ? "No name! Fill?" : "Fill: " + picked.label(),
                fillArmed, fillArmed, lmx, lmy);
        if (hit(lmx, lmy, fillX, cy, fillW, 15)) {
            pendingTip = buildScriptTip(picked.label(), picked.script(), false);
            pendingTip.set(pendingTip.size() - 1, "Puts it in chat without sending");
        }
        drawMiniBtn(g, font, sendX, cy, ix + iw - sendX, 15, sendArmed ? "Confirm?" : "Send",
                sendArmed, picked.danger(), lmx, lmy);
        if (hit(lmx, lmy, sendX, cy, ix + iw - sendX, 15)) {
            pendingTip = buildScriptTip(picked.label(), picked.script(), false);
            pendingTip.set(pendingTip.size() - 1, "Sends now" + (picked.danger() ? " (click twice)" : ""));
        }
        cy += 18;

        // Row 4: 7 sub-tabs: Macros | Punish | Spy | All | PH | Rules | Intel
        String[] tabTips = {
            "Custom multi-command macros",
            "Quick punishments, bans, IP ranges & CoreProtect",
            "Spy toggles, vanish, entity purges & server cleanup",
            "Searchable list of all TFM & server plugin commands",
            "Interactive /ph Punishment History viewer",
            "Official TotalFreedom Conduct Policy ban reasons",
            "Chat UI Copy Utils: captured IPs, UUIDs, Commands & Coords"
        };
        int tabW = (iw - (SUB_TABS.length - 1) * 2) / SUB_TABS.length;
        for (int i = 0; i < SUB_TABS.length; i++) {
            int tx = ix + i * (tabW + 2);
            int tw = (i == SUB_TABS.length - 1) ? (ix + iw - tx) : tabW;
            drawTabBtn(g, font, tx, cy, tw, 15, SUB_TABS[i], data.overlayTab == i, lmx, lmy);
            if (hit(lmx, lmy, tx, cy, tw, 15)) {
                pendingTip = List.of(SUB_TABS[i], tabTips[i]);
            }
        }
        cy += 18;

        int footerH = 14;
        int bodyBottom = y + h - footerH - 3;
        int bodyH = Math.max(24, bodyBottom - cy);

        switch (data.overlayTab) {
            case 0 -> renderMacrosGrid(g, font, ix, cy, iw, bodyH, lmx, lmy);
            case 1 -> renderPunishTab(g, font, ix, cy, iw, bodyH, lmx, lmy);
            case 2 -> renderSpyTab(g, font, ix, cy, iw, bodyH, lmx, lmy);
            case 3 -> renderAllCmdsTab(g, font, ix, cy, iw, bodyH, lmx, lmy);
            case 4 -> renderPhTab(g, font, ix, cy, iw, bodyH, lmx, lmy);
            case 5 -> renderReasonsTab(g, font, ix, cy, iw, bodyH, lmx, lmy);
            case 6 -> renderIntelTab(g, font, ix, cy, iw, bodyH, lmx, lmy);
        }

        // Footer status bar + bottom-right resize grip
        int fy = y + h - footerH;
        g.fill(x + 4, fy, x + w - 4, fy + 1, 0x1AFFFFFF);
        String msg = (System.currentTimeMillis() < statusUntil && !statusText.isEmpty())
                ? statusText : (data.isPrefillMode() ? "Click fills chat (no autosend) · Drag corner resizes" : "L-Click: Run · R-Click: Fill chat");
        int col = (System.currentTimeMillis() < statusUntil && !statusText.isEmpty())
                ? statusColor : PanelButton.TEXT_MUTED;
        g.text(font, PanelButton.ellipsize(font, msg, w - 20), x + 5, fy + 3, col);
        g.text(font, "◢", x + w - 9, fy + 3, resizing ? PanelButton.ACCENT : 0xFF64748B);

        boolean showDropdown = dropdownShowing();
        if (showDropdown) {
            renderPlayerDropdown(g, font, ix, y + HEADER_H + 19, targetW + dropW + 1,
                    Math.min(130, bodyBottom - (y + HEADER_H + 19)), lmx, lmy);
        }

        g.pose().popMatrix();

        if (!showDropdown && pendingTip != null && !pendingTip.isEmpty()) {
            drawTooltipLines(g, font, pendingTip, mouseX, mouseY);
        }
    }

    private static void fillRounded(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int r, int col) {
        if (x2 <= x1 || y2 <= y1) return;
        int cr = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (cr <= 0) {
            g.fill(x1, y1, x2, y2, col);
            return;
        }
        g.fill(x1 + cr, y1, x2 - cr, y2, col);
        g.fill(x1, y1 + cr, x1 + cr, y2 - cr, col);
        g.fill(x2 - cr, y1 + cr, x2, y2 - cr, col);
        if (cr >= 2) {
            g.fill(x1 + 1, y1 + 1, x1 + cr, y1 + cr, col);
            g.fill(x2 - cr, y1 + 1, x2 - 1, y1 + cr, col);
            g.fill(x1 + 1, y2 - cr, x1 + cr, y2 - 1, col);
            g.fill(x2 - cr, y2 - cr, x2 - 1, y2 - 1, col);
        }
    }

    private static void drawInlineBox(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                      String value, String hint, boolean focused, int mx, int my) {
        boolean hov = hit(mx, my, x, y, w, h);
        int border = focused ? PanelButton.ACCENT : (hov ? 0x38FFFFFF : 0x20FFFFFF);
        fillRounded(g, x - 1, y - 1, x + w + 1, y + h + 1, 3, border);
        fillRounded(g, x, y, x + w, y + h, 2, focused ? 0xCC0B0E14 : 0x88000000);
        String v = value == null ? "" : value;
        if (v.isEmpty() && !focused) {
            g.text(font, PanelButton.ellipsize(font, hint, w - 8), x + 5, y + (h - 8) / 2, 0xFF7B8794);
        } else {
            boolean blink = focused && ((System.currentTimeMillis() / 500L) & 1L) == 0L;
            String shown = v;
            int maxTextW = w - 10;
            while (font.width(shown) > maxTextW && shown.length() > 1) {
                shown = shown.substring(1);
            }
            g.text(font, shown + (blink ? "_" : ""), x + 5, y + (h - 8) / 2, 0xFFF2F5FA);
        }
    }

    private void renderMacrosGrid(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        List<Macro> macros = AdminPresets.get().macros;
        int cols = 2, rowH = 21;
        int totalRows = (macros.size() + cols - 1) / cols;
        int maxScroll = Math.max(0, totalRows * rowH - h);
        listScroll = Math.clamp(listScroll, 0, maxScroll);

        g.enableScissor(x, y, x + w, y + h);
        int colW = (w - 6) / cols;
        long now = System.currentTimeMillis();
        for (int i = 0; i < macros.size(); i++) {
            Macro m = macros.get(i);
            int r = i / cols, c = i % cols;
            int bx = x + c * (colW + 4);
            int by = y + r * rowH - listScroll;
            if (by + 18 < y || by > y + h) continue;
            String key = "macro:" + i;
            boolean armed = key.equals(armedKey) && now < armedUntil;
            String label = armed ? "Confirm?" : (m.name == null ? "Macro" : m.name);
            drawMiniBtn(g, font, bx, by, colW, 18, label, armed, m.confirm || armed, mx, my);
            if (my >= y && my < y + h && hit(mx, my, bx, by, colW, 18)) {
                pendingTip = buildScriptTip(m.name == null ? "Macro" : m.name, m.commands, m.confirm);
            }
        }
        g.disableScissor();
        drawScrollbar(g, x + w - 2, y, h, totalRows * rowH, maxScroll);
    }

    private void renderPunishTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        int qw = (w - 6) / 4;
        drawMiniBtn(g, font, x, y, qw, 14, "-s:" + (AdminPresets.silentFlag ? "ON" : "OFF"), AdminPresets.silentFlag, false, mx, my);
        if (hit(mx, my, x, y, qw, 14)) pendingTip = List.of("Silent flag (-s)", "Hides punishment broadcast when supported");
        drawMiniBtn(g, font, x + qw + 2, y, qw, 14, rollbackLabel(), rollbackLit(), false, mx, my);
        if (hit(mx, my, x + qw + 2, y, qw, 14)) pendingTip = List.of("Auto-Rollback flag (-r)", "Includes rollback flag on supported bans");
        drawMiniBtn(g, font, x + (qw + 2) * 2, y, qw, 14, "t:" + AdminPresets.coTime, false, false, mx, my);
        if (hit(mx, my, x + (qw + 2) * 2, y, qw, 14)) pendingTip = List.of("CoreProtect Time: " + AdminPresets.coTime, "Click to cycle duration");
        drawMiniBtn(g, font, x + (qw + 2) * 3, y, w - (qw + 2) * 3, 14, "r:" + AdminPresets.coRadius, false, false, mx, my);
        if (hit(mx, my, x + (qw + 2) * 3, y, w - (qw + 2) * 3, 14)) pendingTip = List.of("CoreProtect Radius: " + AdminPresets.coRadius, "Click to cycle radius");
        renderActionGrid(g, font, x, y + 17, w, Math.max(16, h - 17), punishActions(), mx, my);
    }

    private void renderSpyTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        int tw = (w - 4) / 3;
        drawMiniBtn(g, font, x, y, tw, 14, "Mode: " + spyMode, false, false, mx, my);
        if (hit(mx, my, x, y, tw, 14)) pendingTip = List.of("Spy Mode: " + spyMode, "Click to cycle: ops / admins / all / off");
        drawMiniBtn(g, font, x + tw + 2, y, tw, 14, "All: Ops", false, false, mx, my);
        if (hit(mx, my, x + tw + 2, y, tw, 14)) pendingTip = List.of("Enable CmdSpy, SignSpy, BookSpy & PotionSpy for ops");
        drawMiniBtn(g, font, x + (tw + 2) * 2, y, w - (tw + 2) * 2, 14, "All: Off", false, false, mx, my);

        Data data = AdminPresets.get();
        int by = y + 16;
        int half = (w - 2) / 2;
        drawMiniBtn(g, font, x, by, half, 14, "Bot Tags: " + (data.botDetectorEnabled ? "ON" : "OFF"), data.botDetectorEnabled, false, mx, my);
        if (hit(mx, my, x, by, half, 14)) {
            pendingTip = List.of("Eagler Bot Detector (" + (data.botDetectorEnabled ? "ON" : "OFF") + ")",
                    "Adds [BOT] tag to Tab + Nametags & chat alert", "Command: /eaglerbot toggle");
        }
        drawMiniBtn(g, font, x + half + 2, by, w - half - 2, 14, "Bot AutoBan: " + (data.botAutoBan ? "ON" : "OFF"), data.botAutoBan, data.botAutoBan, mx, my);
        if (hit(mx, my, x + half + 2, by, w - half - 2, 14)) {
            pendingTip = List.of("Bot Auto-Ban (" + (data.botAutoBan ? "ON" : "OFF") + ")",
                    "Automatically runs /gtfo -s <bot> on detection", "Command: /eaglerbot autoban");
        }
        renderActionGrid(g, font, x, by + 17, w, Math.max(16, h - 33), spyActions(), mx, my);
    }

    private void renderAllCmdsTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        String cat = TfmCommands.CATEGORIES.get(allCmdCatIdx);
        String rank = AdminPresets.get().getRankFilter();
        List<CmdEntry> cmds = TfmCommands.filter(overlaySearch, cat, rank);
        int half = (w - 2) / 2;
        drawMiniBtn(g, font, x, y, half, 14, "Cat: " + cat + " (" + cmds.size() + ")", false, false, mx, my);
        drawMiniBtn(g, font, x + half + 2, y, w - half - 2, 14, "Rank: " + rank, !rank.equals("All"), false, mx, my);

        int sy = y + 16;
        drawInlineBox(g, font, x, sy, w, 15, overlaySearch, "Search commands / aliases / ranks...", focusedField == 3, mx, my);

        int ly = sy + 18;
        int lh = Math.max(16, h - 34);
        int rowH = 33;
        int maxScroll = Math.max(0, cmds.size() * rowH - lh);
        listScroll = Math.clamp(listScroll, 0, maxScroll);

        CmdEntry hoveredEntry = null;
        g.enableScissor(x, ly, x + w, ly + lh);
        for (int i = 0; i < cmds.size(); i++) {
            CmdEntry e = cmds.get(i);
            int ry = ly + i * rowH - listScroll;
            if (ry + rowH < ly || ry > ly + lh) continue;
            boolean hov = hit(mx, my, x, ry, w - 4, rowH - 2) && my >= ly && my < ly + lh;
            if (hov) hoveredEntry = e;
            g.fill(x, ry, x + w - 4, ry + rowH - 2, hov ? 0x33FFFFFF : 0x881A2024);
            g.fill(x, ry, x + 2, ry + rowH - 2, e.minRank().color);
            String badge = "[" + e.minRank().label + "]";
            int bw = font.width(badge);
            String title = "/" + e.name() + (e.aliases().isEmpty() ? "" : " (" + e.aliases() + ")");
            g.text(font, PanelButton.ellipsize(font, title, w - bw - 14), x + 5, ry + 2, PanelButton.ACCENT);
            g.text(font, badge, x + w - bw - 6, ry + 2, e.minRank().color);
            g.text(font, PanelButton.ellipsize(font, e.syntax(), w - 10), x + 5, ry + 12, 0xFF7CC8FF);
            g.text(font, PanelButton.ellipsize(font, e.desc(), w - 10), x + 5, ry + 22, PanelButton.TEXT_MUTED);
        }
        g.disableScissor();
        drawScrollbar(g, x + w - 2, ly, lh, cmds.size() * rowH, maxScroll);

        if (hoveredEntry != null && !playerDropdownOpen) {
            drawArgTooltip(g, font, hoveredEntry, mx, my);
        }
    }

    private List<String> buildScriptTip(String title, String script, boolean confirm) {
        List<String> lines = new ArrayList<>();
        String resolved = AdminPresets.resolveFirst(Minecraft.getInstance(), script,
                AdminPresets.targetPlayer, AdminPresets.reason, AdminPresets.duration,
                AdminPresets.coTime, AdminPresets.coRadius);
        lines.add((resolved != null && !resolved.isEmpty()) ? ("/" + resolved) : title);
        if (script != null && script.contains("\n")) {
            long count = script.lines().filter(s -> !s.isBlank()).count();
            if (count > 1) lines.add("+" + (count - 1) + " more command(s) in sequence");
        }
        if (confirm && !AdminPresets.get().isPrefillMode()) {
            lines.add("Requires 2-click confirm (RClick fills chat)");
        } else {
            lines.add(AdminPresets.get().isPrefillMode() ? "Click: Fill chat (no autosend)" : "LClick: Run | RClick: Fill chat");
        }
        return lines;
    }

    private void drawArgTooltip(GuiGraphicsExtractor g, Font font, CmdEntry e, int mx, int my) {
        List<String> lines = new ArrayList<>();
        lines.add(e.syntax());
        lines.addAll(e.argHelp());
        drawTooltipLines(g, font, lines, mx, my);
    }

    private void drawTooltipLines(GuiGraphicsExtractor g, Font font, List<String> lines, int mx, int my) {
        int maxW = 0;
        for (String s : lines) maxW = Math.max(maxW, font.width(s));
        int tw = Math.min(280, maxW + 10);
        int th = lines.size() * 10 + 8;
        int tx = (getX() - tw - 4 >= 2) ? (getX() - tw - 4) : Math.min(screenW - tw - 2, mx + 10);
        int ty = Math.clamp(my - 4, 2, Math.max(2, screenH - th - 4));
        fillRounded(g, tx - 1, ty - 1, tx + tw + 1, ty + th + 1, 4, 0x38FFFFFF);
        fillRounded(g, tx, ty, tx + tw, ty + th, 3, 0xF212161E);
        for (int i = 0; i < lines.size(); i++) {
            int col = (i == 0) ? 0xFF7CC8FF : PanelButton.TEXT_PRIMARY;
            g.text(font, PanelButton.ellipsize(font, lines.get(i), tw - 8), tx + 5, ty + 4 + i * 10, col);
        }
    }

    private void renderActionGrid(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                  List<QuickAction> actions, int mx, int my) {
        int cols = 2, rowH = 21;
        int totalRows = (actions.size() + cols - 1) / cols;
        int maxScroll = Math.max(0, totalRows * rowH - h);
        listScroll = Math.clamp(listScroll, 0, maxScroll);

        g.enableScissor(x, y, x + w, y + h);
        int colW = (w - 6) / cols;
        long now = System.currentTimeMillis();
        for (int i = 0; i < actions.size(); i++) {
            QuickAction a = actions.get(i);
            int r = i / cols, c = i % cols;
            int bx = x + c * (colW + 4);
            int by = y + r * rowH - listScroll;
            if (by + 18 < y || by > y + h) continue;
            boolean armed = a.danger && a.key().equals(armedKey) && now < armedUntil;
            drawMiniBtn(g, font, bx, by, colW, 18, armed ? "Confirm?" : a.label(), armed, a.danger, mx, my);
            if (my >= y && my < y + h && hit(mx, my, bx, by, colW, 18)) {
                pendingTip = buildScriptTip(a.label(), a.script(), a.danger);
            }
        }
        g.disableScissor();
        drawScrollbar(g, x + w - 2, y, h, totalRows * rowH, maxScroll);
    }

    private void renderPhTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        PunishmentHistoryStore.Snapshot snap = PunishmentHistoryStore.snapshot();
        int navW = 16, pageLabelW = 34;
        int fetchW = w - navW * 2 - pageLabelW - 6;
        String fetchLbl = (AdminPresets.targetPlayer == null || AdminPresets.targetPlayer.isBlank())
                ? "Fetch /ph" : ("PH: " + AdminPresets.targetPlayer);
        drawMiniBtn(g, font, x, y, fetchW, 14, fetchLbl, false, false, mx, my);
        if (hit(mx, my, x, y, fetchW, 14)) {
            pendingTip = List.of("Punishment History",
                    "LClick: Smart PH (User + auto IP via /ips or /seen)",
                    "RClick: Prefill /ph {player} 1");
        }
        int px = x + fetchW + 2;
        drawMiniBtn(g, font, px, y, navW, 14, "<", false, false, mx, my);
        g.text(font, snap.page() + "/" + snap.totalPages(), px + navW + 4, y + 3, PanelButton.TEXT_MUTED);
        drawMiniBtn(g, font, x + w - navW, y, navW, 14, ">", false, false, mx, my);

        int ly = y + 17;
        int detailH = (selectedPhIndex >= 0 && selectedPhIndex < snap.entries().size()) ? 44 : 0;
        int lh = Math.max(24, h - 17 - (detailH > 0 ? detailH + 3 : 0));

        if (!snap.error().isEmpty()) {
            g.text(font, PanelButton.ellipsize(font, snap.error(), w), x + 2, ly + 4, PanelButton.DANGER);
            return;
        }
        if (snap.updatedMs() == 0L) {
            g.text(font, "Click Fetch /ph or run /ph <player>", x + 2, ly + 6, PanelButton.TEXT_MUTED);
            return;
        }
        if (snap.empty() || snap.entries().isEmpty()) {
            g.text(font, "No history for " + snap.target(), x + 2, ly + 6, PanelButton.TEXT_MUTED);
            return;
        }

        int rowH = 22;
        int maxScroll = Math.max(0, snap.entries().size() * rowH - lh);
        listScroll = Math.clamp(listScroll, 0, maxScroll);

        g.enableScissor(x, ly, x + w, ly + lh);
        for (int i = 0; i < snap.entries().size(); i++) {
            PunishmentHistoryStore.Entry e = snap.entries().get(i);
            int ry = ly + i * rowH - listScroll;
            if (ry + rowH < ly || ry > ly + lh) continue;
            boolean sel = (i == selectedPhIndex);
            boolean hov = hit(mx, my, x, ry, w - 4, rowH - 1) && my >= ly && my < ly + lh;
            g.fill(x, ry, x + w - 4, ry + rowH - 1, sel ? 0x55FFB347 : (hov ? 0x33FFFFFF : 0x881A2024));
            int tCol = PunishmentHistoryStore.typeColor(e.type());
            g.fill(x, ry, x + 2, ry + rowH - 1, tCol);

            String line1 = "#" + e.number() + " " + e.type() + " by " + e.actor();
            g.text(font, PanelButton.ellipsize(font, line1, w - 10), x + 5, ry + 2, tCol);
            String sub = e.appliedRelative() + (e.reason().isEmpty() ? "" : (" - " + e.reason()));
            g.text(font, PanelButton.ellipsize(font, sub, w - 10), x + 5, ry + 12, PanelButton.TEXT_MUTED);
        }
        g.disableScissor();
        drawScrollbar(g, x + w - 2, ly, lh, snap.entries().size() * rowH, maxScroll);

        if (detailH > 0) {
            PunishmentHistoryStore.Entry e = snap.entries().get(selectedPhIndex);
            int dy = ly + lh + 3;
            g.fill(x, dy, x + w, dy + detailH, 0xEE101417);
            g.outline(x, dy, w, detailH, PanelButton.ACCENT);
            g.text(font, PanelButton.ellipsize(font, e.type() + " -> " + e.target() + " (by " + e.actor() + ")", w - 6),
                    x + 3, dy + 3, PunishmentHistoryStore.typeColor(e.type()));
            g.text(font, PanelButton.ellipsize(font, "Applied: " + e.appliedRelative() + " | Exp: " + e.expiresRelative(), w - 6),
                    x + 3, dy + 13, PanelButton.TEXT_PRIMARY);
            g.text(font, PanelButton.ellipsize(font, "Reason: " + (e.reason().isEmpty() ? "(none)" : e.reason()), w - 6),
                    x + 3, dy + 23, PanelButton.ACCENT_HOVER);
            g.text(font, PanelButton.ellipsize(font, "Raw: " + e.appliedRaw() + (e.source().isEmpty() ? "" : " | " + e.source()), w - 6),
                    x + 3, dy + 33, PanelButton.TEXT_MUTED);
        }
    }

    private void renderReasonsTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        int saveW = 36;
        int catAreaW = w - saveW - 3;
        int cw = (catAreaW - 8) / 5;
        drawMiniBtn(g, font, x, y, cw, 14, "Cat I", reasonCategory == 1, reasonCategory == 1, mx, my);
        drawMiniBtn(g, font, x + cw + 2, y, cw, 14, "Cat II", reasonCategory == 2, false, mx, my);
        drawMiniBtn(g, font, x + (cw + 2) * 2, y, cw, 14, "Cat III", reasonCategory == 3, false, mx, my);
        drawMiniBtn(g, font, x + (cw + 2) * 3, y, cw, 14, "Smite", reasonCategory == AdminPresets.SMITE_CATEGORY, false, mx, my);
        drawMiniBtn(g, font, x + (cw + 2) * 4, y, catAreaW - (cw + 2) * 4, 14, "Saved", reasonCategory == 0, false, mx, my);
        drawMiniBtn(g, font, x + w - saveW, y, saveW, 14, "+Save", false, false, mx, my);

        int ly = y + 17;
        int lh = Math.max(16, h - 17);
        int rowH = 16;

        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        if (reasonCategory == 0) {
            for (String r : AdminPresets.get().reasons) {
                labels.add(r);
                values.add(r);
            }
        } else {
            for (PolicyReason pr : AdminPresets.reasonsForCategory(reasonCategory)) {
                // Rules are too long for a row, but smite reasons fit.
                labels.add(reasonCategory == AdminPresets.SMITE_CATEGORY ? pr.reasonText() : pr.shortLabel());
                values.add(pr.reasonText());
            }
        }

        int maxScroll = Math.max(0, labels.size() * rowH - lh);
        listScroll = Math.clamp(listScroll, 0, maxScroll);

        g.enableScissor(x, ly, x + w, ly + lh);
        for (int i = 0; i < labels.size(); i++) {
            int ry = ly + i * rowH - listScroll;
            if (ry + rowH < ly || ry > ly + lh) continue;
            boolean sel = values.get(i).equals(AdminPresets.reason);
            boolean hov = hit(mx, my, x, ry, w - 4, rowH - 1) && my >= ly && my < ly + lh;
            int bg = sel ? 0x55FFB347 : (hov ? 0x33FFFFFF : 0x881A2024);
            g.fill(x, ry, x + w - 4, ry + rowH - 1, bg);
            int badgeCol = switch (reasonCategory) {
                case 1 -> PanelButton.DANGER;
                case 2 -> PanelButton.ACCENT;
                case 3 -> 0xFF72D879;
                default -> 0xFF7CC8FF;
            };
            g.fill(x, ry, x + 2, ry + rowH - 1, badgeCol);
            g.text(font, PanelButton.ellipsize(font, labels.get(i), w - 12), x + 5, ry + 4,
                    sel ? PanelButton.ACCENT_HOVER : PanelButton.TEXT_PRIMARY);
        }
        g.disableScissor();
        drawScrollbar(g, x + w - 2, ly, lh, labels.size() * rowH, maxScroll);
    }

    private void renderIntelTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        String target = AdminPresets.targetPlayer == null ? "" : AdminPresets.targetPlayer.trim();
        String ip = IntelStore.ipFor(target);
        String uuid = IntelStore.uuidFor(target);

        // Row 1: Quick-copy pills for current target (User | IP | /24 | UUID)
        int qw = (w - 6) / 4;
        drawMiniBtn(g, font, x, y, qw, 14, "Copy User", false, false, mx, my);
        if (hit(mx, my, x, y, qw, 14)) {
            pendingTip = List.of("Copy Target Username", target.isEmpty() ? "(no target set)" : target);
        }
        drawMiniBtn(g, font, x + qw + 2, y, qw, 14, "Copy IP", !ip.isEmpty(), false, mx, my);
        if (hit(mx, my, x + qw + 2, y, qw, 14)) {
            pendingTip = List.of("Copy Target IP", ip.isEmpty() ? "(run /seen or /findip first)" : ip);
        }
        drawMiniBtn(g, font, x + (qw + 2) * 2, y, qw, 14, "Copy /24", !ip.isEmpty(), false, mx, my);
        if (hit(mx, my, x + (qw + 2) * 2, y, qw, 14)) {
            pendingTip = List.of("Copy /24 Range", ip.isEmpty() ? "(no IP captured)" : AdminPresets.toRange24(ip));
        }
        int lastW = w - (qw + 2) * 3;
        drawMiniBtn(g, font, x + (qw + 2) * 3, y, lastW, 14, "Copy UUID", !uuid.isEmpty(), false, mx, my);
        if (hit(mx, my, x + (qw + 2) * 3, y, lastW, 14)) {
            pendingTip = List.of("Copy Target UUID", uuid.isEmpty() ? "(run /seen first)" : uuid);
        }

        // Row 2: Filter pills (IPs | UUIDs | Cmds | Coords | Clr)
        int fy = y + 16;
        int clrW = 24;
        int fAreaW = w - clrW - 3;
        int fw = (fAreaW - 6) / 4;
        String[] modes = {"IPs", "UUIDs", "Cmds", "Coords"};
        for (int i = 0; i < 4; i++) {
            int fx = x + i * (fw + 2);
            int bw = (i == 3) ? (fAreaW - i * (fw + 2)) : fw;
            drawMiniBtn(g, font, fx, fy, bw, 14, modes[i], intelMode == i, false, mx, my);
        }
        drawMiniBtn(g, font, x + w - clrW, fy, clrW, 14, "Clr", false, true, mx, my);
        if (hit(mx, my, x + w - clrW, fy, clrW, 14)) {
            pendingTip = List.of("Clear captured chat intel");
        }

        int ly = fy + 17;
        int lh = Math.max(16, h - 33);
        List<String> items = switch (intelMode) {
            case 0 -> IntelStore.recentIps();
            case 1 -> IntelStore.recentUuids();
            case 2 -> IntelStore.recentCommands();
            default -> IntelStore.recentCoords();
        };

        if (items.isEmpty()) {
            String emptyHint = switch (intelMode) {
                case 0 -> "No IPs captured yet (run /seen or /findip)";
                case 1 -> "No UUIDs captured yet (run /seen)";
                case 2 -> "No commands captured yet (enable /cmdspy)";
                default -> "No coordinates captured from chat yet";
            };
            g.text(font, PanelButton.ellipsize(font, emptyHint, w - 4), x + 2, ly + 4, PanelButton.TEXT_MUTED);
            return;
        }

        int rowH = 16;
        int maxScroll = Math.max(0, items.size() * rowH - lh);
        listScroll = Math.clamp(listScroll, 0, maxScroll);

        g.enableScissor(x, ly, x + w, ly + lh);
        for (int i = 0; i < items.size(); i++) {
            String val = items.get(i);
            int ry = ly + i * rowH - listScroll;
            if (ry + rowH < ly || ry > ly + lh) continue;
            boolean hov = hit(mx, my, x, ry, w - 4, rowH - 1) && my >= ly && my < ly + lh;
            g.fill(x, ry, x + w - 4, ry + rowH - 1, hov ? 0x33FFFFFF : 0x881A2024);
            int accent = switch (intelMode) {
                case 0 -> 0xFF7CC8FF;
                case 1 -> 0xFFC084FC;
                case 2 -> 0xFFFBBF24;
                default -> 0xFF4ADE80;
            };
            g.fill(x, ry, x + 2, ry + rowH - 1, accent);

            String owner = intelMode == 0 ? IntelStore.playerForIp(val)
                    : (intelMode == 1 ? IntelStore.playerForUuid(val) : "");
            int tagW = owner.isEmpty() ? 0 : (font.width(owner) + 6);
            String shown = PanelButton.ellipsize(font, val, Math.max(30, w - 12 - tagW));
            g.text(font, shown, x + 5, ry + 4, PanelButton.TEXT_PRIMARY);
            if (!owner.isEmpty()) {
                g.text(font, owner, x + w - 6 - font.width(owner), ry + 4, accent);
            }
            if (hov) {
                String rHint = switch (intelMode) {
                    case 0 -> "RClick: Prefill /banip " + val;
                    case 1 -> owner.isEmpty() ? "RClick: Copy UUID" : ("RClick: Set target " + owner);
                    case 2 -> "RClick: Prefill command in chat";
                    default -> "RClick: Prefill /tp " + val;
                };
                pendingTip = owner.isEmpty()
                        ? List.of(val, "LClick: Copy to clipboard", rHint)
                        : List.of(val + " (" + owner + ")", "LClick: Copy to clipboard", rHint);
            }
        }
        g.disableScissor();
        drawScrollbar(g, x + w - 2, ly, lh, items.size() * rowH, maxScroll);
    }

    private void renderPlayerDropdown(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int mx, int my) {
        List<DropdownEntry> entries = visibleTargets();
        int rowH = 15;
        int boxH = Math.max(rowH + 4, Math.min(h, entries.size() * rowH + 4));
        int maxScroll = Math.max(0, entries.size() * rowH - (boxH - 4));
        playerScroll = Math.clamp(playerScroll, 0, maxScroll);

        fillRounded(g, x - 1, y - 1, x + w + 1, y + boxH + 1, 4, 0x38FFFFFF);
        fillRounded(g, x, y, x + w, y + boxH, 3, 0xF412161E);
        if (entries.isEmpty()) {
            g.text(font, "No players/IPs yet", x + 5, y + 4, PanelButton.TEXT_MUTED);
            return;
        }
        g.enableScissor(x + 1, y + 2, x + w - 1, y + boxH - 2);
        for (int i = 0; i < entries.size(); i++) {
            int ry = y + 2 + i * rowH - playerScroll;
            if (ry + rowH < y || ry > y + boxH) continue;
            DropdownEntry e = entries.get(i);
            boolean sel = e.value().equalsIgnoreCase(AdminPresets.targetPlayer);
            boolean hov = hit(mx, my, x + 1, ry, w - 2, rowH) && my >= y + 2 && my < y + boxH - 2;
            if (sel) g.fill(x + 1, ry, x + w - 1, ry + rowH, 0x55FFB347);
            else if (hov) g.fill(x + 1, ry, x + w - 1, ry + rowH, 0x33FFFFFF);
            int tw = e.tag().isEmpty() ? 0 : font.width(e.tag()) + 4;
            g.text(font, PanelButton.ellipsize(font, e.value(), w - tw - 10), x + 5, ry + 3,
                    sel ? PanelButton.ACCENT : PanelButton.TEXT_PRIMARY);
            if (!e.tag().isEmpty()) {
                g.text(font, e.tag(), x + w - tw - 2, ry + 3, e.tagColor());
            }
        }
        g.disableScissor();
    }

    private static void drawTabBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                   String label, boolean active, int mx, int my) {
        boolean hov = hit(mx, my, x, y, w, h);
        if (active) {
            fillRounded(g, x, y, x + w, y + h, 3, 0x28FFFFFF);
            g.fill(x + 3, y + h - 2, x + w - 3, y + h, PanelButton.ACCENT);
        } else if (hov) {
            fillRounded(g, x, y, x + w, y + h, 3, 0x18FFFFFF);
        }
        String text = PanelButton.ellipsize(font, label, w - 4);
        int col = active ? 0xFFF2F5FA : (hov ? 0xFFD6E0EA : 0xFF94A3B8);
        g.text(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2, col);
    }

    private static void drawMiniBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                    String label, boolean selected, boolean danger, int mx, int my) {
        boolean hov = hit(mx, my, x, y, w, h);
        int fill = danger
                ? (selected ? 0x77E05C5C : 0x44E05C5C)
                : (selected ? 0x55FFB347 : 0x22FFFFFF);
        fillRounded(g, x, y, x + w, y + h, 3, fill);
        if (hov) {
            fillRounded(g, x, y, x + w, y + h, 3, 0x1EFFFFFF);
        }
        g.fill(x + 3, y, x + w - 3, y + 1, 0x1CFFFFFF);
        String text = PanelButton.ellipsize(font, label, w - 4);
        int col = selected ? 0xFFFFFFFF : (hov ? 0xFFFFFFFF : 0xFFE5EAF0);
        g.text(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2, col);
    }

    private void restoreChatFocus() {
        if (parentScreen != null) {
            for (GuiEventListener child : parentScreen.children()) {
                if (child instanceof EditBox box) {
                    parentScreen.setFocused(box);
                    return;
                }
            }
        }
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused && focusedField != 0);
        if (focused && focusedField == 0) {
            restoreChatFocus();
        }
    }

    private void drawScrollbar(GuiGraphicsExtractor g, int x, int y, int h, int contentH, int maxScroll) {
        if (maxScroll <= 0 || contentH <= 0) return;
        int barH = Math.max(12, (int) ((h / (double) contentH) * h));
        int barY = y + (int) ((listScroll / (double) maxScroll) * (h - barH));
        g.fill(x, y, x + 2, y + h, 0x33FFFFFF);
        g.fill(x, barY, x + 2, barY + barH, PanelButton.ACCENT);
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---------------------------------------------------------------- Input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double smx = event.x(), smy = event.y();
        double mx = toLocalX(smx), my = toLocalY(smy);
        int btn = event.button();
        boolean rightClick = (btn == 3);
        syncBounds();
        Data data = AdminPresets.get();
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();

        if (!isMouseOver(smx, smy)) {
            focusedField = 0;
            playerDropdownOpen = false;
            return false;
        }

        if (data.overlayCollapsed) {
            dragging = true;
            dragMoved = false;
            dragStartX = (int) smx;
            dragStartY = (int) smy;
            dragOffX = (int) smx - x;
            dragOffY = (int) smy - y;
            focusedField = 0;
            restoreChatFocus();
            return true;
        }

        int collapseX = x + w - 17;
        int panelBtnX = collapseX - 36;
        int scaleBtnX = panelBtnX - 30;
        int modeBtnX = scaleBtnX - 74;
        if (hit(mx, my, collapseX, y + 2, 15, 14)) {
            data.overlayCollapsed = !data.overlayCollapsed;
            playerDropdownOpen = false;
            focusedField = 0;
            AdminPresets.save();
            syncBounds();
            return true;
        }
        if (hit(mx, my, panelBtnX, y + 2, 34, 14)) {
            Minecraft.getInstance().gui.setScreen(new AdminPanelScreen(parentScreen));
            return true;
        }
        if (hit(mx, my, scaleBtnX, y + 2, 28, 14)) {
            data.overlayScale = nextScale(rightClick ? -1 : 1);
            AdminPresets.save();
            syncBounds();
            return true;
        }
        if (hit(mx, my, modeBtnX, y + 2, 72, 14)) {
            data.overlayPrefillMode = !data.isPrefillMode();
            AdminPresets.save();
            setStatus(data.isPrefillMode() ? "AutoSend OFF: clicks fill chat" : "AutoSend ON: L=Send, R=Fill chat", 0xFF7CC8FF);
            return true;
        }
        if (hit(mx, my, x, y, w, HEADER_H)) {
            dragging = true;
            dragMoved = false;
            dragStartX = (int) smx;
            dragStartY = (int) smy;
            dragOffX = (int) smx - x;
            dragOffY = (int) smy - y;
            focusedField = 0;
            return true;
        }

        // Bottom-right resize grip
        if (hit(mx, my, x + w - 14, y + h - 14, 14, 14)) {
            resizing = true;
            resizeStartX = (int) smx;
            resizeStartY = (int) smy;
            resizeStartW = w;
            resizeStartH = h;
            focusedField = 0;
            return true;
        }

        int pad = 5;
        int ix = x + pad;
        int iw = w - pad * 2;
        int cy = y + HEADER_H + 4;
        int durW = 58;
        int dropW = 16;
        int targetW = iw - durW - dropW - 4;
        int footerH = 14;
        int bodyBottom = y + h - footerH - 3;

        if (dropdownShowing()) {
            int dy = y + HEADER_H + 19;
            List<DropdownEntry> entries = visibleTargets();
            int rowH = 15;
            int boxH = Math.max(rowH + 4, Math.min(130, Math.min(bodyBottom - dy, entries.size() * rowH + 4)));
            if (hit(mx, my, ix, dy, targetW + dropW + 1, boxH)) {
                int idx = (int) ((my - (dy + 2) + playerScroll) / rowH);
                if (idx >= 0 && idx < entries.size()) {
                    AdminPresets.targetPlayer = entries.get(idx).value();
                    setStatus("Target: " + AdminPresets.targetPlayer, 0xFF72D879);
                }
                playerDropdownOpen = false;
                focusField(0);
                return true;
            }
            playerDropdownOpen = false;
        }

        if (hit(mx, my, ix, cy, targetW, 15)) {
            if (rightClick) {
                AdminPresets.targetPlayer = "";
                focusField(0);
                setStatus("Target cleared", PanelButton.TEXT_MUTED);
            } else {
                focusField(1);
                playerDropdownOpen = false;
                playerScroll = 0;
            }
            return true;
        }
        if (hit(mx, my, ix + targetW + 1, cy, dropW, 15)) {
            focusField(0);
            if (rightClick) {
                AdminPresets.targetPlayer = "";
                setStatus("Target cleared", PanelButton.TEXT_MUTED);
            } else {
                playerDropdownOpen = !playerDropdownOpen;
                playerScroll = 0;
            }
            return true;
        }
        if (hit(mx, my, ix + targetW + dropW + 4, cy, durW, 15)) {
            focusField(0);
            List<String> durs = AdminPresets.get().durations;
            int next = (durs.indexOf(AdminPresets.duration) + 1) % durs.size();
            setTime(durs.get(next));
            return true;
        }
        cy += 18;

        if (hit(mx, my, ix, cy, iw, 16)) {
            if (rightClick) {
                AdminPresets.reason = "";
                focusField(0);
            } else {
                focusField(2);
            }
            return true;
        } else {
            focusField(0);
        }
        cy += 19;

        int timeW = 62, rbW = 48;
        int fillX = ix + timeW + rbW + 6;
        int fillW = (ix + iw - fillX - 2) / 2;
        int sendX = fillX + fillW + 2;
        if (hit(mx, my, ix, cy, timeW, 15)) {
            if (rightClick) {
                setTime("");
            } else {
                setTime("");
                focusField(4);
            }
            return true;
        }
        if (hit(mx, my, ix + timeW + 3, cy, rbW, 15)) {
            AdminPresets.rollbackFlag = !AdminPresets.rollbackFlag;
            return true;
        }
        boolean fill = hit(mx, my, fillX, cy, fillW, 15);
        if (fill || hit(mx, my, sendX, cy, ix + iw - sendX, 15)) {
            QuickAction a = pickedAction();
            trigger(a.script(), a.needsPlayer(), a.danger(), "send:" + a.key(), fill, true, fill ? null : a.afterRun());
            return true;
        }
        cy += 18;

        int tabW = (iw - (SUB_TABS.length - 1) * 2) / SUB_TABS.length;
        for (int i = 0; i < SUB_TABS.length; i++) {
            int tx = ix + i * (tabW + 2);
            int tw = (i == SUB_TABS.length - 1) ? (ix + iw - tx) : tabW;
            if (hit(mx, my, tx, cy, tw, 15)) {
                data.overlayTab = i;
                listScroll = 0;
                armedKey = null;
                AdminPresets.save();
                return true;
            }
        }
        cy += 18;

        int bodyH = Math.max(24, bodyBottom - cy);
        if (!hit(mx, my, ix, cy, iw, bodyH)) return true;

        return switch (data.overlayTab) {
            case 0 -> clickMacrosGrid(mx, my, ix, cy, iw, bodyH, rightClick);
            case 1 -> clickPunishTab(mx, my, ix, cy, iw, bodyH, rightClick);
            case 2 -> clickSpyTab(mx, my, ix, cy, iw, bodyH, rightClick);
            case 3 -> clickAllCmdsTab(mx, my, ix, cy, iw, bodyH, rightClick);
            case 4 -> clickPhTab(mx, my, ix, cy, iw, bodyH, rightClick);
            case 5 -> clickReasonsTab(mx, my, ix, cy, iw, bodyH);
            case 6 -> clickIntelTab(mx, my, ix, cy, iw, bodyH, rightClick);
            default -> true;
        };
    }

    private boolean clickMacrosGrid(double mx, double my, int x, int y, int w, int h, boolean rightClick) {
        List<Macro> macros = AdminPresets.get().macros;
        int cols = 2, rowH = 21, colW = (w - 6) / cols;
        for (int i = 0; i < macros.size(); i++) {
            int r = i / cols, c = i % cols;
            int bx = x + c * (colW + 4);
            int by = y + r * rowH - listScroll;
            if (by + 18 < y || by > y + h) continue;
            if (hit(mx, my, bx, by, colW, 18)) {
                Macro m = macros.get(i);
                pickedKey = "macro:" + i;
                trigger(m.commands, m.needsPlayer, m.confirm, "macro:" + i, rightClick, null);
                return true;
            }
        }
        return true;
    }

    private boolean clickPunishTab(double mx, double my, int x, int y, int w, int h, boolean rightClick) {
        int qw = (w - 6) / 4;
        if (hit(mx, my, x, y, qw, 14)) { AdminPresets.silentFlag = !AdminPresets.silentFlag; return true; }
        if (hit(mx, my, x + qw + 2, y, qw, 14)) { AdminPresets.rollbackFlag = !AdminPresets.rollbackFlag; return true; }
        if (hit(mx, my, x + (qw + 2) * 2, y, qw, 14)) {
            setTime(CO_TIMES.get((CO_TIMES.indexOf(AdminPresets.coTime) + 1) % CO_TIMES.size()));
            return true;
        }
        if (hit(mx, my, x + (qw + 2) * 3, y, w - (qw + 2) * 3, 14)) {
            AdminPresets.coRadius = CO_RADII.get((CO_RADII.indexOf(AdminPresets.coRadius) + 1) % CO_RADII.size());
            return true;
        }
        return clickActionGrid(mx, my, x, y + 17, w, Math.max(16, h - 17), punishActions(), rightClick);
    }

    private boolean clickSpyTab(double mx, double my, int x, int y, int w, int h, boolean rightClick) {
        int tw = (w - 4) / 3;
        if (hit(mx, my, x, y, tw, 14)) {
            spyMode = SPY_MODES.get((SPY_MODES.indexOf(spyMode) + 1) % SPY_MODES.size());
            return true;
        }
        if (hit(mx, my, x + tw + 2, y, tw, 14)) {
            trigger("cmdspy ops\nsignspy ops\nbookspy ops\npotionspy ops", false, false, "allspyops", rightClick, null);
            return true;
        }
        if (hit(mx, my, x + (tw + 2) * 2, y, w - (tw + 2) * 2, 14)) {
            trigger("cmdspy off\nsignspy off\nbookspy off\npotionspy off", false, false, "allspyoff", rightClick, null);
            return true;
        }
        int by = y + 16;
        int half = (w - 2) / 2;
        if (hit(mx, my, x, by, half, 14)) {
            Data d = AdminPresets.get();
            d.botDetectorEnabled = !d.botDetectorEnabled;
            AdminPresets.save();
            setStatus("Bot Tags: " + (d.botDetectorEnabled ? "ON" : "OFF"), d.botDetectorEnabled ? 0xFF72D879 : PanelButton.TEXT_MUTED);
            return true;
        }
        if (hit(mx, my, x + half + 2, by, w - half - 2, 14)) {
            Data d = AdminPresets.get();
            d.botAutoBan = !d.botAutoBan;
            AdminPresets.save();
            setStatus("Bot AutoBan: " + (d.botAutoBan ? "ON" : "OFF"), d.botAutoBan ? PanelButton.DANGER : PanelButton.TEXT_MUTED);
            return true;
        }
        return clickActionGrid(mx, my, x, by + 17, w, Math.max(16, h - 33), spyActions(), rightClick);
    }

    private boolean clickAllCmdsTab(double mx, double my, int x, int y, int w, int h, boolean rightClick) {
        int half = (w - 2) / 2;
        if (hit(mx, my, x, y, half, 14)) {
            allCmdCatIdx = (allCmdCatIdx + 1) % TfmCommands.CATEGORIES.size();
            listScroll = 0;
            return true;
        }
        if (hit(mx, my, x + half + 2, y, w - half - 2, 14)) {
            Data data = AdminPresets.get();
            int cur = TfmCommands.RANK_FILTERS.indexOf(data.getRankFilter());
            data.rankFilter = TfmCommands.RANK_FILTERS.get((cur + 1) % TfmCommands.RANK_FILTERS.size());
            AdminPresets.save();
            listScroll = 0;
            return true;
        }
        int sy = y + 16;
        if (hit(mx, my, x, sy, w, 15)) {
            if (rightClick) {
                overlaySearch = "";
                listScroll = 0;
                focusField(0);
            } else {
                focusField(3);
            }
            return true;
        }
        int ly = sy + 18;
        int lh = Math.max(16, h - 34);
        if (!hit(mx, my, x, ly, w, lh)) return true;
        String cat = TfmCommands.CATEGORIES.get(allCmdCatIdx);
        List<CmdEntry> cmds = TfmCommands.filter(overlaySearch, cat, AdminPresets.get().getRankFilter());
        int idx = (int) ((my - ly + listScroll) / 33);
        if (idx >= 0 && idx < cmds.size()) {
            CmdEntry e = cmds.get(idx);
            boolean needsP = e.usage().contains("{player}");
            // Ban and tempban go through the builders so the -s / rollback toggles apply.
            String usage = switch (e.name()) {
                case "ban" -> AdminPresets.buildBanCmd();
                case "tempban" -> AdminPresets.buildTempbanCmd();
                default -> e.usage();
            };
            pickedKey = switch (e.name()) {
                case "ban" -> "ban";
                case "tempban" -> "tban";
                default -> "allcmd:" + e.name();
            };
            trigger(usage, needsP, false, "allcmd:" + e.name(), rightClick, null);
        }
        return true;
    }

    private boolean clickActionGrid(double mx, double my, int x, int y, int w, int h, List<QuickAction> actions, boolean rightClick) {
        int cols = 2, rowH = 21, colW = (w - 6) / cols;
        for (int i = 0; i < actions.size(); i++) {
            int r = i / cols, c = i % cols;
            int bx = x + c * (colW + 4);
            int by = y + r * rowH - listScroll;
            if (by + 18 < y || by > y + h) continue;
            if (hit(mx, my, bx, by, colW, 18)) {
                QuickAction a = actions.get(i);
                pickedKey = a.key();
                trigger(a.script(), a.needsPlayer(), a.danger(), a.key(), rightClick, a.afterRun());
                return true;
            }
        }
        return true;
    }

    private boolean clickPhTab(double mx, double my, int x, int y, int w, int h, boolean rightClick) {
        PunishmentHistoryStore.Snapshot snap = PunishmentHistoryStore.snapshot();
        int navW = 16, pageLabelW = 34;
        int fetchW = w - navW * 2 - pageLabelW - 6;
        if (hit(mx, my, x, y, fetchW, 14)) {
            selectedPhIndex = -1;
            listScroll = 0;
            if (!rightClick) {
                String t = AdminPresets.targetPlayer == null ? "" : AdminPresets.targetPlayer.trim();
                if (t.isEmpty()) {
                    setStatus("Set a target player/IP first", PanelButton.DANGER);
                } else {
                    SmartPhLookup.run(t);
                    setStatus("Smart PH: " + t + " + IP", 0xFF7CC8FF);
                }
            } else {
                trigger("ph {player} 1", true, false, "phfetch", true, true, null);
            }
            return true;
        }
        int px = x + fetchW + 2;
        if (hit(mx, my, px, y, navW, 14) && snap.page() > 1 && !snap.target().isEmpty()) {
            selectedPhIndex = -1;
            listScroll = 0;
            trigger("ph " + snap.target() + " " + (snap.page() - 1), false, false, "phprev", rightClick, true, null);
            return true;
        }
        if (hit(mx, my, x + w - navW, y, navW, 14) && snap.page() < snap.totalPages() && !snap.target().isEmpty()) {
            selectedPhIndex = -1;
            listScroll = 0;
            trigger("ph " + snap.target() + " " + (snap.page() + 1), false, false, "phnext", rightClick, true, null);
            return true;
        }

        int ly = y + 17;
        int detailH = (selectedPhIndex >= 0 && selectedPhIndex < snap.entries().size()) ? 44 : 0;
        int lh = Math.max(24, h - 17 - (detailH > 0 ? detailH + 3 : 0));
        if (hit(mx, my, x, ly, w, lh)) {
            int idx = (int) ((my - ly + listScroll) / 22);
            if (idx >= 0 && idx < snap.entries().size()) {
                selectedPhIndex = (selectedPhIndex == idx) ? -1 : idx;
            }
        }
        return true;
    }

    private boolean clickReasonsTab(double mx, double my, int x, int y, int w, int h) {
        int saveW = 36;
        int catAreaW = w - saveW - 3;
        int cw = (catAreaW - 8) / 5;
        if (hit(mx, my, x, y, cw, 14)) { reasonCategory = 1; listScroll = 0; return true; }
        if (hit(mx, my, x + cw + 2, y, cw, 14)) { reasonCategory = 2; listScroll = 0; return true; }
        if (hit(mx, my, x + (cw + 2) * 2, y, cw, 14)) { reasonCategory = 3; listScroll = 0; return true; }
        if (hit(mx, my, x + (cw + 2) * 3, y, cw, 14)) { reasonCategory = AdminPresets.SMITE_CATEGORY; listScroll = 0; return true; }
        if (hit(mx, my, x + (cw + 2) * 4, y, catAreaW - (cw + 2) * 4, 14)) { reasonCategory = 0; listScroll = 0; return true; }
        if (hit(mx, my, x + w - saveW, y, saveW, 14)) {
            String cur = AdminPresets.reason == null ? "" : AdminPresets.reason.trim();
            if (!cur.isEmpty() && !AdminPresets.get().reasons.contains(cur)) {
                AdminPresets.get().reasons.addFirst(cur);
                AdminPresets.save();
                setStatus("Saved custom reason", 0xFF72D879);
            } else {
                setStatus(cur.isEmpty() ? "Type a reason first" : "Already saved", PanelButton.ACCENT);
            }
            return true;
        }

        int ly = y + 17;
        int lh = Math.max(16, h - 17);
        int rowH = 16;
        if (!hit(mx, my, x, ly, w, lh)) return true;

        int idx = (int) ((my - ly + listScroll) / rowH);
        if (reasonCategory == 0) {
            List<String> saved = AdminPresets.get().reasons;
            if (idx >= 0 && idx < saved.size()) {
                AdminPresets.reason = saved.get(idx);
                setStatus("Reason set", 0xFF72D879);
            }
        } else {
            List<PolicyReason> list = AdminPresets.reasonsForCategory(reasonCategory);
            if (idx >= 0 && idx < list.size()) {
                PolicyReason pr = list.get(idx);
                AdminPresets.reason = pr.reasonText();
                setStatus("Set: " + pr.shortLabel(), 0xFF72D879);
            }
        }
        return true;
    }

    private boolean clickIntelTab(double mx, double my, int x, int y, int w, int h, boolean rightClick) {
        String target = AdminPresets.targetPlayer == null ? "" : AdminPresets.targetPlayer.trim();
        String ip = IntelStore.ipFor(target);
        String uuid = IntelStore.uuidFor(target);

        int qw = (w - 6) / 4;
        if (hit(mx, my, x, y, qw, 14)) {
            if (!target.isEmpty()) copyToClipboard(target, "User");
            else setStatus("No target set", PanelButton.DANGER);
            return true;
        }
        if (hit(mx, my, x + qw + 2, y, qw, 14)) {
            if (!ip.isEmpty()) copyToClipboard(ip, "IP");
            else setStatus("No IP for target", PanelButton.DANGER);
            return true;
        }
        if (hit(mx, my, x + (qw + 2) * 2, y, qw, 14)) {
            if (!ip.isEmpty()) copyToClipboard(AdminPresets.toRange24(ip), "/24");
            else setStatus("No IP for target", PanelButton.DANGER);
            return true;
        }
        if (hit(mx, my, x + (qw + 2) * 3, y, w - (qw + 2) * 3, 14)) {
            if (!uuid.isEmpty()) copyToClipboard(uuid, "UUID");
            else setStatus("No UUID for target", PanelButton.DANGER);
            return true;
        }

        int fy = y + 16;
        int clrW = 24;
        int fAreaW = w - clrW - 3;
        int fw = (fAreaW - 6) / 4;
        for (int i = 0; i < 4; i++) {
            int fx = x + i * (fw + 2);
            int bw = (i == 3) ? (fAreaW - i * (fw + 2)) : fw;
            if (hit(mx, my, fx, fy, bw, 14)) {
                intelMode = i;
                listScroll = 0;
                return true;
            }
        }
        if (hit(mx, my, x + w - clrW, fy, clrW, 14)) {
            IntelStore.clearCaptured();
            listScroll = 0;
            setStatus("Cleared captured intel", PanelButton.ACCENT);
            return true;
        }

        int ly = fy + 17;
        int lh = Math.max(16, h - 33);
        if (!hit(mx, my, x, ly, w, lh)) return true;

        List<String> items = switch (intelMode) {
            case 0 -> IntelStore.recentIps();
            case 1 -> IntelStore.recentUuids();
            case 2 -> IntelStore.recentCommands();
            default -> IntelStore.recentCoords();
        };
        int idx = (int) ((my - ly + listScroll) / 16);
        if (idx >= 0 && idx < items.size()) {
            String val = items.get(idx);
            if (!rightClick) {
                String lbl = switch (intelMode) {
                    case 0 -> "IP";
                    case 1 -> "UUID";
                    case 2 -> "Cmd";
                    default -> "Coords";
                };
                copyToClipboard(val, lbl);
            } else {
                Minecraft mc = Minecraft.getInstance();
                switch (intelMode) {
                    case 0 -> {
                        AdminPresets.targetPlayer = val;
                        ChatPrefill.prefill(mc, "banip " + val + " " + (AdminPresets.reason == null ? "" : AdminPresets.reason));
                        setStatus("Filled /banip " + val, PanelButton.ACCENT);
                    }
                    case 1 -> {
                        String owner = IntelStore.playerForUuid(val);
                        if (!owner.isEmpty()) {
                            AdminPresets.targetPlayer = owner;
                            setStatus("Target: " + owner, 0xFF72D879);
                        } else {
                            copyToClipboard(val, "UUID");
                        }
                    }
                    case 2 -> {
                        ChatPrefill.prefill(mc, val.startsWith("/") ? val.substring(1) : val);
                        setStatus("Filled command", PanelButton.ACCENT);
                    }
                    default -> {
                        ChatPrefill.prefill(mc, "tp " + val);
                        setStatus("Filled /tp " + val, PanelButton.ACCENT);
                    }
                }
            }
        }
        return true;
    }

    private void copyToClipboard(String text, String label) {
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
        setStatus("Copied " + label + ": " + text, 0xFF7CC8FF);
    }

    private void updateActiveDrag(int mx, int my) {
        if (resizing) {
            Data data = AdminPresets.get();
            float s = uiScale();
            data.overlayW = Math.clamp(resizeStartW + Math.round((float) (mx - resizeStartX) / s), MIN_W, Math.min(MAX_W, Math.round((screenW - 6) / s)));
            data.overlayH = Math.clamp(resizeStartH + Math.round((float) (my - resizeStartY) / s), MIN_H, Math.min(MAX_H, Math.round((screenH - 26) / s)));
            syncBounds();
            return;
        }
        if (dragging) {
            if (Math.hypot(mx - dragStartX, my - dragStartY) > 3.0) {
                dragMoved = true;
            }
            if (dragMoved) {
                setPosition(mx - dragOffX, my - dragOffY);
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
        Data data = AdminPresets.get();
        if (data.overlayCollapsed && !dragMoved) {
            data.overlayCollapsed = false;
            syncBounds();
        }
        data.overlayX = getX();
        data.overlayY = getY();
        AdminPresets.save();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (!isMouseOver(mx, my) || AdminPresets.get().overlayCollapsed) {
            return false;
        }
        if (dropdownShowing()) {
            playerScroll = Math.max(0, playerScroll - (int) (dy * 24));
        } else {
            listScroll = Math.max(0, listScroll - (int) (dy * 24));
        }
        return true;
    }

    private void focusField(int field) {
        focusedField = field;
        if (parentScreen != null) {
            if (field != 0) {
                parentScreen.setFocused(this);
            } else {
                restoreChatFocus();
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (focusedField == 0) return false;
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            focusField(0);
            return true;
        }
        if (key == InputConstants.KEY_TAB && focusedField == 1) {
            List<DropdownEntry> found = visibleTargets();
            if (!found.isEmpty()) setFocusedValue(found.getFirst().value());
            return true;
        }
        if (key == InputConstants.KEY_BACKSPACE) {
            String cur = getFocusedValue();
            if (!cur.isEmpty()) setFocusedValue(cur.substring(0, cur.length() - 1));
            return true;
        }
        if (event.hasControlDown() && key == InputConstants.KEY_V) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
            if (clip != null && !clip.isEmpty()) {
                String clean = clip.replaceAll("[\\r\\n]+", " ");
                String cur = getFocusedValue();
                int max = focusedField == 1 ? 64 : 256;
                setFocusedValue((cur + clean).substring(0, Math.min(max, cur.length() + clean.length())));
            }
            return true;
        }
        if (event.hasControlDown() && key == InputConstants.KEY_A) {
            setFocusedValue("");
            return true;
        }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (focusedField == 0) return false;
        int cp = event.codepoint();
        if (cp >= 32 && cp != 127) {
            String cur = getFocusedValue();
            int max = focusedField == 1 ? 64 : 256;
            if (cur.length() < max) {
                setFocusedValue(cur + Character.toString(cp));
            }
        }
        return true;
    }

    private String getFocusedValue() {
        String s = switch (focusedField) {
            case 1 -> AdminPresets.targetPlayer;
            case 2 -> AdminPresets.reason;
            case 3 -> overlaySearch;
            case 4 -> AdminPresets.duration;
            default -> "";
        };
        return s == null ? "" : s;
    }

    private void setFocusedValue(String v) {
        if (focusedField == 1) {
            AdminPresets.targetPlayer = v;
            playerDropdownOpen = false;
            playerScroll = 0;
        }
        else if (focusedField == 4) {
            String clean = v.replaceAll("[^A-Za-z0-9]", "");
            setTime(clean.substring(0, Math.min(12, clean.length())));
        }
        else if (focusedField == 2) AdminPresets.reason = v;
        else if (focusedField == 3) {
            overlaySearch = v;
            listScroll = 0;
        }
    }
}
