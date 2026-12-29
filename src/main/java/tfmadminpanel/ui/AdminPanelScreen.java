package tfmadminpanel.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.AdminPresets.Macro;
import tfmadminpanel.AdminPresets.PolicyReason;
import tfmadminpanel.ChatPrefill;
import tfmadminpanel.CrashGuard;
import tfmadminpanel.ExpelGuard;
import tfmadminpanel.IntelStore;
import tfmadminpanel.PunishmentHistoryStore;
import tfmadminpanel.PunishmentLog;
import tfmadminpanel.ReportCleaner;
import tfmadminpanel.ServerFeed;
import tfmadminpanel.TfmCommands;
import tfmadminpanel.TfmCommands.CmdEntry;
import tfmadminpanel.compat.CompatScreen;
import tfmadminpanel.toolkit.Toolkit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Standalone TotalFreedomMod + CoreProtect Admin Control Panel.
 */
public class AdminPanelScreen extends CompatScreen {
    private static final String[] TABS = {"Punish", "CoreProt", "Server", "Spy", "Cmds", "Macros", "Feed", "History", "Extras"};
    private static final List<String> CO_ACTIONS = List.of("all", "+block", "-block", "container", "click", "chat", "command", "kill", "session");
    private static final List<String> SPY_MODES = List.of("ops", "admins", "all", "off");

    private static int activeTab = 0;
    private static int sidebarMode = 0; // 0=Online, 1=Recent/Offline, 2=Captured IPs
    private static int punishReasonCat = 2; // 1=Cat I, 2=Cat II, 3=Cat III, 0=Saved
    private static String cmdCategory = "All";
    private static String playerSearch = "";
    private static String coAction = "all";
    private static String spyMode = "ops";
    private static String chatInput = "";
    private static String blockInput = "tnt";
    private static String cmdSearch = "";
    private static String customCmd = "";
    private static boolean showMiniFeed = false;
    private static String feedSearch = "";
    private static int feedFilter = 0; // 0=All, 1=Server/TFM/CO, 2=Player Chat
    private static String feedCmdInput = "";

    private static int editingMacroIndex = -1;
    private static String editMacroName = "";
    private static String editMacroCommands = "";
    private static boolean editMacroNeedsPlayer = true;
    private static boolean editMacroConfirm = false;

    private final @Nullable Screen parent;
    private @Nullable String armedKey;
    private long armedUntil;
    private Component status = Component.empty();
    private int statusColor = 0xFF72D879;
    private long statusUntil;

    private record TargetRow(String value, String meta, int metaColor) {
    }

    private PanelScrollList<TargetRow> playerList;
    private EditBox targetBox;
    private EditBox reasonBox;
    private EditBox coTimeBox;
    private EditBox coRadiusBox;
    private EditBox cmdBarBox;
    private PanelScrollList<CmdEntry> cmdList;
    private @Nullable CmdEntry hoveredCmd;
    private PanelScrollList<Macro> macroList;
    private PanelScrollList<ServerFeed.Entry> feedList;
    private PanelScrollList<PunishmentHistoryStore.Entry> phList;
    private long lastPhUpdated = -1L;
    private int selectedPhIdx = -1;
    private int lastFeedSize = -1;
    private String lastFeedTop = "";

    public AdminPanelScreen(@Nullable Screen parent) {
        super(Component.translatable("gui.tfmadminpanel.title"));
        this.parent = parent;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private void showOk(Component msg) {
        status = msg;
        statusColor = 0xFF72D879;
        statusUntil = System.currentTimeMillis() + 3500L;
    }

    private void showError(String msg) {
        status = Component.literal(msg);
        statusColor = PanelButton.DANGER;
        statusUntil = System.currentTimeMillis() + 3500L;
    }

    @Override
    protected void init() {
        AdminPresets.get();
        int sideX = 6;
        int sideW = Math.min(144, Math.max(114, width / 4));

        // Sidebar mode pills: Online | Recent | IPs
        String[] sModes = {"Online", "Recent", "IPs"};
        int smW = (sideW - 4) / 3;
        for (int i = 0; i < 3; i++) {
            int idx = i;
            int sx = sideX + i * (smW + 2);
            int sw = (i == 2) ? (sideX + sideW - sx) : smW;
            addRenderableWidget(PanelButton.of(sx, 20, sw, 14, Component.literal(sModes[i]), () -> {
                sidebarMode = idx;
                rebuildWidgets();
            }).selected(sidebarMode == i));
        }

        EditBox searchBox = addRenderableWidget(new EditBox(font, sideX, 37, sideW, 16, Component.literal("Search")));
        searchBox.setHint(Component.literal("Filter...").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setValue(playerSearch);
        searchBox.setResponder(v -> {
            playerSearch = v;
            refreshPlayers();
        });

        int listTop = 56;
        int listH = Math.max(40, height - listTop - 64);
        playerList = addRenderableWidget(new PanelScrollList<>(sideX, listTop, sideW, listH, 16, this::renderPlayerRow, (row, i, lx) -> {
            AdminPresets.targetPlayer = row.value();
            if (targetBox != null) targetBox.setValue(AdminPresets.targetPlayer);
        }));
        refreshPlayers();

        targetBox = addRenderableWidget(new EditBox(font, sideX, height - 58, sideW, 16, Component.literal("Target")));
        targetBox.setHint(Component.literal("Player or IP...").withStyle(ChatFormatting.DARK_GRAY));
        targetBox.setMaxLength(64);
        targetBox.setValue(AdminPresets.targetPlayer);
        targetBox.setResponder(v -> AdminPresets.targetPlayer = v.trim());

        int mainX = sideX + sideW + 8;
        int mainW = width - mainX - 6;

        // Top-right toggles: AutoSend + Chat HUD overlay + live bottom feed drawer
        boolean autoSend = !AdminPresets.get().isPrefillMode();
        addRenderableWidget(PanelButton.of(width - 258, 2, 88, 15,
                Component.literal("AutoSend: " + (autoSend ? "ON" : "OFF")), () -> {
                    AdminPresets.get().overlayPrefillMode = autoSend;
                    AdminPresets.save();
                    rebuildWidgets();
                }).selected(autoSend).danger(autoSend));

        boolean chatHudOn = AdminPresets.get().overlayEnabled;
        addRenderableWidget(PanelButton.of(width - 166, 2, 84, 15,
                Component.literal("Chat HUD: " + (chatHudOn ? "ON" : "OFF")), () -> {
                    AdminPresets.get().overlayEnabled = !AdminPresets.get().overlayEnabled;
                    AdminPresets.save();
                    rebuildWidgets();
                }).selected(chatHudOn));

        addRenderableWidget(PanelButton.of(width - 78, 2, 72, 15,
                Component.literal("Feed: " + (showMiniFeed ? "ON" : "OFF")), () -> {
                    showMiniFeed = !showMiniFeed;
                    rebuildWidgets();
                }).selected(showMiniFeed));

        int tabW = (mainW - (TABS.length - 1) * 2) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int idx = i;
            addRenderableWidget(PanelButton.of(mainX + i * (tabW + 2), 20, tabW, 18, Component.literal(TABS[i]), () -> {
                activeTab = idx;
                armedKey = null;
                rebuildWidgets();
            }).selected(activeTab == i));
        }

        int miniFeedH = (showMiniFeed && activeTab != 6) ? Math.min(64, Math.max(44, height / 5)) : 0;
        int bodyY = 44;
        int bodyH = height - bodyY - 24 - (miniFeedH > 0 ? miniFeedH + 4 : 0);
        feedList = null;
        phList = null;
        switch (activeTab) {
            case 0 -> buildPunishTab(mainX, bodyY, mainW, bodyH);
            case 1 -> buildCoreProtectTab(mainX, bodyY, mainW, bodyH);
            case 2 -> buildServerTab(mainX, bodyY, mainW, bodyH);
            case 3 -> buildSpyChatTab(mainX, bodyY, mainW, bodyH);
            case 4 -> buildCommandsTab(mainX, bodyY, mainW, bodyH);
            case 5 -> buildMacrosTab(mainX, bodyY, mainW, bodyH);
            case 6 -> buildLiveFeedTab(mainX, bodyY, mainW, bodyH);
            case 7 -> buildHistoryTab(mainX, bodyY, mainW, bodyH);
            case 8 -> buildExtrasTab(mainX, bodyY, mainW, bodyH);
        }

        if (miniFeedH > 0) {
            int fy = bodyY + bodyH + 4;
            feedList = addRenderableWidget(new PanelScrollList<>(mainX, fy, mainW, miniFeedH, 11, this::renderFeedRow, (e, i, lx) -> {
                minecraft.keyboardHandler.setClipboard(e.plain());
                showOk(Component.literal("Copied line to clipboard"));
            }));
            refreshFeed(true);
        }

        addRenderableWidget(PanelButton.of(sideX, height - 24, sideW, 18, Component.literal("Close"), this::onClose));
    }

    private long playersRefreshed;

    private void refreshPlayers() {
        if (playerList == null) return;
        List<TargetRow> out = new ArrayList<>();
        String q = playerSearch.toLowerCase(Locale.ROOT).trim();
        if (sidebarMode == 0) {
            if (minecraft.getConnection() != null) {
                List<PlayerInfo> online = new ArrayList<>(minecraft.getConnection().getOnlinePlayers());
                online.sort(Comparator.comparing(p -> p.getProfile().name().toLowerCase(Locale.ROOT)));
                for (PlayerInfo p : online) {
                    String name = p.getProfile().name();
                    if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q)) continue;
                    int ping = p.getLatency();
                    String meta = ping > 0 ? ping + "ms" : "";
                    int col = ping < 80 ? 0xFF55FF55 : (ping < 180 ? 0xFFFFFF55 : 0xFFFF5555);
                    out.add(new TargetRow(name, meta, col));
                }
            }
        } else if (sidebarMode == 1) {
            for (String name : IntelStore.recentPlayers()) {
                if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q)) continue;
                String ip = IntelStore.ipFor(name);
                out.add(new TargetRow(name, ip.isEmpty() ? "seen" : "IP", ip.isEmpty() ? PanelButton.TEXT_MUTED : 0xFF7CC8FF));
            }
        } else {
            for (String ip : IntelStore.recentIps()) {
                if (!q.isEmpty() && !ip.toLowerCase(Locale.ROOT).contains(q)) continue;
                out.add(new TargetRow(ip, "IP", 0xFF7CC8FF));
            }
        }
        playerList.setEntries(out);
    }

    private void renderPlayerRow(GuiGraphicsExtractor g, TargetRow row, int idx, int x, int y, int w, int h, boolean hovered) {
        String name = row.value();
        boolean sel = name.equalsIgnoreCase(AdminPresets.targetPlayer);
        if (sel) g.fill(x, y, x + w, y + h, 0x55FFB347);
        else if (hovered) g.fill(x, y, x + w, y + h, 0x28FFFFFF);
        int metaW = font.width(row.meta());
        g.text(font, PanelButton.ellipsize(font, name, w - metaW - 8), x + 3, y + 4, sel ? PanelButton.ACCENT : PanelButton.TEXT_PRIMARY);
        if (!row.meta().isEmpty()) g.text(font, row.meta(), x + w - metaW - 3, y + 4, row.metaColor());
    }

    // ---------------------------------------------------------------- Tab 0: Punish

    private void buildPunishTab(int x, int y, int w, int h) {
        int saveBtnW = 54;
        reasonBox = addRenderableWidget(new EditBox(font, x, y, w - saveBtnW - 4, 16, Component.literal("Reason")));
        reasonBox.setHint(Component.literal("Custom ban / mute / warn reason...").withStyle(ChatFormatting.DARK_GRAY));
        reasonBox.setMaxLength(256);
        reasonBox.setValue(AdminPresets.reason);
        reasonBox.setResponder(v -> AdminPresets.reason = v);
        addRenderableWidget(PanelButton.of(x + w - saveBtnW, y, saveBtnW, 16, Component.literal("+ Save"), () -> {
            String cur = AdminPresets.reason == null ? "" : AdminPresets.reason.trim();
            if (!cur.isEmpty() && !AdminPresets.get().reasons.contains(cur)) {
                AdminPresets.get().reasons.addFirst(cur);
                AdminPresets.save();
                showOk(Component.literal("Saved custom reason"));
                rebuildWidgets();
            } else {
                showError(cur.isEmpty() ? "Type a reason first" : "Already saved");
            }
        }));
        y += 19;

        // Conduct Policy category selector: Cat I (Perm) | Cat II (Temp) | Cat III (Minor) | Smite | Saved
        String[] catLabels = {"Cat I: Perm", "Cat II: Temp", "Cat III: Minor", "Smite", "Saved"};
        int[] catIds = {1, 2, 3, AdminPresets.SMITE_CATEGORY, 0};
        int catW = (w - 8) / 5;
        for (int i = 0; i < 5; i++) {
            int cid = catIds[i];
            int cx = x + i * (catW + 2);
            int cw = (i == 4) ? (x + w - cx) : catW;
            addRenderableWidget(PanelButton.of(cx, y, cw, 15, Component.literal(catLabels[i]), () -> {
                punishReasonCat = cid;
                rebuildWidgets();
            }).selected(punishReasonCat == cid).danger(cid == 1 && punishReasonCat == 1));
        }
        y += 17;

        // Quick reason chips for selected category (up to 2 compact rows)
        List<String> chipLabels = new ArrayList<>();
        List<String> chipValues = new ArrayList<>();
        if (punishReasonCat == 0) {
            for (String r : AdminPresets.get().reasons) {
                chipLabels.add(r);
                chipValues.add(r);
            }
        } else {
            for (PolicyReason pr : AdminPresets.reasonsForCategory(punishReasonCat)) {
                chipLabels.add(pr.shortLabel());
                chipValues.add(pr.reasonText());
            }
        }
        int colsPerRow = Math.max(3, Math.min(5, w / 82));
        int maxChips = Math.min(chipLabels.size(), colsPerRow * 2);
        int rowsUsed = Math.max(1, (maxChips + colsPerRow - 1) / colsPerRow);
        for (int i = 0; i < maxChips; i++) {
            int r = i / colsPerRow;
            int c = i % colsPerRow;
            int inRow = Math.min(colsPerRow, maxChips - r * colsPerRow);
            int cw = (w - (inRow - 1) * 2) / inRow;
            String lbl = chipLabels.get(i);
            String val = chipValues.get(i);
            addRenderableWidget(PanelButton.of(x + c * (cw + 2), y + r * 16, cw, 14, Component.literal(lbl), () -> {
                AdminPresets.reason = val;
                if (reasonBox != null) reasonBox.setValue(val);
            }).selected(val.equals(AdminPresets.reason)).danger(punishReasonCat == 1));
        }
        y += rowsUsed * 16 + 3;

        int third = (w - 8) / 3;
        List<String> durs = AdminPresets.get().durations;
        addRenderableWidget(PanelButton.of(x, y, third, 16, Component.literal("Dur: " + AdminPresets.duration), () -> {
            int next = (durs.indexOf(AdminPresets.duration) + 1) % durs.size();
            AdminPresets.duration = durs.get(next);
            rebuildWidgets();
        }));
        addRenderableWidget(PanelButton.of(x + third + 4, y, third, 16, Component.literal("Silent (-s): " + (AdminPresets.silentFlag ? "ON" : "OFF")), () -> {
            AdminPresets.silentFlag = !AdminPresets.silentFlag;
            rebuildWidgets();
        }).selected(AdminPresets.silentFlag));
        addRenderableWidget(PanelButton.of(x + (third + 4) * 2, y, w - (third + 4) * 2, 16,
                Component.literal("Rollback: " + (AdminPresets.rollbackFlag ? "ON" : "OFF")), () -> {
            AdminPresets.rollbackFlag = !AdminPresets.rollbackFlag;
            rebuildWidgets();
        }).selected(AdminPresets.rollbackFlag));
        y += 20;

        List<ActionBtn> actions = List.of(
                new ActionBtn("Ban", true, () -> runPlayerCmd(AdminPresets.buildBanCmd())),
                new ActionBtn("Tempban", true, () -> runPlayerCmd(AdminPresets.buildTempbanCmd())),
                new ActionBtn("Noob", true, () -> runPlayerCmd(AdminPresets.buildNoobCmd())),
                new ActionBtn("Kick", false, () -> runPlayerCmd("kick " + (AdminPresets.silentFlag ? "-s " : "") + "{player} {reason}")),

                new ActionBtn("Unban", false, () -> runPlayerCmd("unban " + (AdminPresets.silentFlag ? "-s " : "") + "{player}")),
                new ActionBtn("Unban -r", false, () -> runPlayerCmd("unban " + (AdminPresets.silentFlag ? "-s " : "") + "-r {player}")),
                new ActionBtn("Ban IP", true, () -> runPlayerCmd("banip {player} {reason}")),
                new ActionBtn("Unban IP", false, () -> runPlayerCmd("unbanip {ip}")),

                new ActionBtn("Ban Name", true, () -> runPlayerCmd("banname {player} {reason}")),
                new ActionBtn("Mute (stfu)", false, () -> runPlayerCmd("stfu {player} {reason}")),
                new ActionBtn("Seen", false, () -> runPlayerCmd("seen {player}")),

                new ActionBtn("Alts", false, () -> runPlayerCmd("alts player {player}")),
                new ActionBtn("WhoIs", false, () -> runPlayerCmd("whois {player}")),
                new ActionBtn("Ban Info", false, () -> runPlayerCmd("baninfo {player}")),
                new ActionBtn("Find IP", false, () -> runPlayerCmd("findip {player}")),

                new ActionBtn("OpenInv", false, () -> runPlayerCmd("openinv {player}")),
                new ActionBtn("OpenEnder", false, () -> runPlayerCmd("openender {player}")),
                new ActionBtn("ClearInv", false, () -> runPlayerCmd("clearinventory {player}")),
                new ActionBtn("Undisguise", false, () -> runPlayerCmd("undisguiseplayer {player}")),

                new ActionBtn("TPO", false, () -> runPlayerCmd("tpo {player}")),
                new ActionBtn("TPOHere", false, () -> runPlayerCmd("tpohere {player}")),
                new ActionBtn("Vanish (/v)", false, () -> runCmd("vanish")),
                new ActionBtn("SocialSpy", false, () -> runCmd("socialspy")),

                new ActionBtn("Lockup 24h", true, () -> runPlayerCmd("lockup {player}")),
                new ActionBtn("Lockup Off", false, () -> runPlayerCmd("lockup off {player}")),
                new ActionBtn("Freeze", false, () -> runPlayerCmd("freeze {player} on")),
                new ActionBtn("Unfreeze", false, () -> runPlayerCmd("freeze {player} off")),

                new ActionBtn("Cage", false, () -> runPlayerCmd("cage {player}")),
                new ActionBtn("Block Cmds", false, () -> runPlayerCmd("blockcmd {player}")),
                new ActionBtn("Smite", false, () -> runPlayerCmd("smite {player} {reason}")),
                new ActionBtn("Warn", false, () -> runPlayerCmd("warn {player} {reason}")),

                new ActionBtn("Add Strike", false, () -> runPlayerCmd("strikes add {player}")),
                new ActionBtn("Clear Strikes", false, () -> runPlayerCmd("strikes clear {player}")),
                new ActionBtn("Clear Counter", false, () -> {
                    String player = AdminPresets.targetPlayer;
                    if (player.isBlank()) showError("Select a player first");
                    else if (PunishmentLog.clear(player)) showOk(Component.literal("Smites and warnings of " + player + " are back to 0"));
                    else showError(player + " has no smites or warnings to clear");
                }),
                new ActionBtn("Deop", false, () -> runPlayerCmd("deop {player}")),
                new ActionBtn("WhoHas TNT", false, () -> runCmd("whohas tnt")),

                new ActionBtn("History (PH)", false, () -> {
                    if (AdminPresets.targetPlayer.isBlank()) {
                        showError("Select a player or enter a name/IP first");
                        return;
                    }
                    runCmdDirect("ph {player} 1");
                    activeTab = 7;
                    selectedPhIdx = -1;
                    rebuildWidgets();
                }),
                new ActionBtn("Premium?", false, () -> runPlayerCmd("premium {player}")),
                new ActionBtn("TP to Player", false, () -> runPlayerCmd("tp {player}")),
                new ActionBtn("Adventure", false, () -> runPlayerCmd("adventure {player}")),

                new ActionBtn("AutoClear", false, () -> runPlayerCmd("autoclear {player}")),
                new ActionBtn("AutoTP", false, () -> runPlayerCmd("autotp {player}")),
                new ActionBtn("Crash", true, () -> runPlayerCmd("crash {player}")),
                new ActionBtn("Ban + RB", true, () -> runPlayerCmd("ban {player} {reason}\nco rb u:{player} t:{time} r:{radius}"))
        );
        layoutGrid(x, y, w, h - (y - 44), 4, actions);
    }

    // ---------------------------------------------------------------- Tab 1: CoreProtect

    private void buildCoreProtectTab(int x, int y, int w, int h) {
        int third = (w - 8) / 3;
        coTimeBox = addRenderableWidget(new EditBox(font, x, y, third, 16, Component.literal("Time")));
        coTimeBox.setHint(Component.literal("Time (e.g. 1h)").withStyle(ChatFormatting.DARK_GRAY));
        coTimeBox.setValue(AdminPresets.coTime);
        coTimeBox.setResponder(v -> AdminPresets.coTime = v.trim());

        coRadiusBox = addRenderableWidget(new EditBox(font, x + third + 4, y, third, 16, Component.literal("Radius")));
        coRadiusBox.setHint(Component.literal("Radius (e.g. 30)").withStyle(ChatFormatting.DARK_GRAY));
        coRadiusBox.setValue(AdminPresets.coRadius);
        coRadiusBox.setResponder(v -> AdminPresets.coRadius = v.trim());

        addRenderableWidget(PanelButton.of(x + (third + 4) * 2, y - 1, w - (third + 4) * 2, 18,
                Component.literal("Act: " + coAction), () -> {
            coAction = CO_ACTIONS.get((CO_ACTIONS.indexOf(coAction) + 1) % CO_ACTIONS.size());
            rebuildWidgets();
        }));
        y += 22;

        String[] times = {"10m", "30m", "1h", "6h", "1d", "7d", "30d"};
        int tw = (w - (times.length - 1) * 2) / times.length;
        for (int i = 0; i < times.length; i++) {
            String t = times[i];
            addRenderableWidget(PanelButton.of(x + i * (tw + 2), y, tw, 15, Component.literal(t), () -> {
                AdminPresets.coTime = t;
                if (coTimeBox != null) coTimeBox.setValue(t);
            }));
        }
        y += 18;

        String[] radii = {"5", "15", "30", "50", "100", "#global"};
        int rw = (w - (radii.length - 1) * 2) / radii.length;
        for (int i = 0; i < radii.length; i++) {
            String r = radii[i];
            addRenderableWidget(PanelButton.of(x + i * (rw + 2), y, rw, 15, Component.literal("r:" + r), () -> {
                AdminPresets.coRadius = r;
                if (coRadiusBox != null) coRadiusBox.setValue(r);
            }));
        }
        y += 22;

        List<ActionBtn> actions = List.of(
                new ActionBtn("Toggle Inspect", false, () -> runCmd("co i")),
                new ActionBtn("Near (/co near)", false, () -> runCmd("co near")),
                new ActionBtn("Undo (/co undo)", false, () -> runCmd("co undo")),
                new ActionBtn("Status", false, () -> runCmd("co status")),

                new ActionBtn("Lookup Target", false, () -> runPlayerCmd(coCmd("l", true, null))),
                new ActionBtn("Lookup Area", false, () -> runCmd(coCmd("l", false, null))),
                new ActionBtn("Rollback Target", true, () -> runPlayerCmd(coCmd("rb", true, null))),
                new ActionBtn("Restore Target", false, () -> runPlayerCmd(coCmd("rs", true, null))),

                new ActionBtn("Target Chat Log", false, () -> runPlayerCmd(coCmd("l", true, "chat"))),
                new ActionBtn("Target Cmd Log", false, () -> runPlayerCmd(coCmd("l", true, "command"))),
                new ActionBtn("Target Containers", false, () -> runPlayerCmd(coCmd("l", true, "container"))),
                new ActionBtn("Rollback Area", true, () -> runCmd(coCmd("rb", false, null)))
        );
        layoutGrid(x, y, w, h - (y - 44), 4, actions);
    }

    private String coCmd(String sub, boolean withUser, @Nullable String forcedAction) {
        StringBuilder sb = new StringBuilder("co ").append(sub);
        if (withUser) sb.append(" u:{player}");
        if (!AdminPresets.coTime.isBlank()) sb.append(" t:").append(AdminPresets.coTime);
        if (!AdminPresets.coRadius.isBlank()) sb.append(" r:").append(AdminPresets.coRadius);
        String act = forcedAction != null ? forcedAction : coAction;
        if (act != null && !act.isBlank() && !act.equals("all")) sb.append(" a:").append(act);
        return sb.toString();
    }

    // ---------------------------------------------------------------- Tab 2: Server & World

    private void buildServerTab(int x, int y, int w, int h) {
        EditBox bBox = addRenderableWidget(new EditBox(font, x, y, Math.min(140, w / 3), 16, Component.literal("Block/Item")));
        bBox.setHint(Component.literal("Block/item id...").withStyle(ChatFormatting.DARK_GRAY));
        bBox.setValue(blockInput);
        bBox.setResponder(v -> blockInput = v.trim());
        int bx = x + bBox.getWidth() + 4;
        int bw = (w - bBox.getWidth() - 16) / 4;
        addRenderableWidget(PanelButton.of(bx, y - 1, bw, 18, Component.literal("Restrict"), () -> runCmd("restrictblock block " + blockInput)));
        addRenderableWidget(PanelButton.of(bx + (bw + 4), y - 1, bw, 18, Component.literal("WhoHas"), () -> runCmd("whohas " + blockInput)));
        addRenderableWidget(PanelButton.of(bx + (bw + 4) * 2, y - 1, bw, 18, Component.literal("WhoHas Clear"), () -> runCmd("whohas -clear " + blockInput)));
        addRenderableWidget(PanelButton.of(bx + (bw + 4) * 3, y - 1, w - (bx - x) - (bw + 4) * 3, 18, Component.literal("/ro 50"),
                () -> runCmd("ro " + blockInput + " 50" + (AdminPresets.targetPlayer.isEmpty() ? "" : " {player}"))));
        y += 22;

        List<ActionBtn> actions = List.of(
                new ActionBtn("Purge All Entities", false, () -> runCmd("entitywipe\nmobpurge\naeclear")),
                new ActionBtn("Entity Wipe", false, () -> runCmd("entitywipe")),
                new ActionBtn("Mob Purge", false, () -> runCmd("mobpurge")),
                new ActionBtn("AE Clear", false, () -> runCmd("aeclear")),

                new ActionBtn("Clean Chat", false, () -> runCmd("cleanchat")),
                new ActionBtn("Mute All", true, () -> runCmd("stfu all")),
                new ActionBtn("Unmute All", false, () -> runCmd("stfu purge")),
                new ActionBtn("Purge All (TFM)", true, () -> runCmd("purgeall")),

                new ActionBtn("Whitelist ON", false, () -> runCmd("whitelist on")),
                new ActionBtn("Whitelist OFF", false, () -> runCmd("whitelist off")),
                new ActionBtn("WL AddAll", false, () -> runCmd("whitelist addall")),
                new ActionBtn("WL Add Target", false, () -> runPlayerCmd("whitelist add {player}")),

                new ActionBtn("Toggle Redstone", false, () -> runCmd("settings toggle redstone")),
                new ActionBtn("Toggle Explosives", false, () -> runCmd("settings toggle explosives")),
                new ActionBtn("Toggle Fire", false, () -> runCmd("settings toggle firespread")),
                new ActionBtn("Toggle Fluids", false, () -> runCmd("settings toggle fluidspread")),

                new ActionBtn("Toggle Water", false, () -> runCmd("settings toggle waterplace")),
                new ActionBtn("Toggle LavaDmg", false, () -> runCmd("settings toggle lavadmg")),
                new ActionBtn("Toggle Signs", false, () -> runCmd("settings toggle signplace")),
                new ActionBtn("Toggle FallBlks", false, () -> runCmd("settings toggle fallingblocks")),

                new ActionBtn("Toggle NoNuke", false, () -> runCmd("settings toggle nonuke")),
                new ActionBtn("Toggle ReqMove", false, () -> runCmd("settings toggle requiremovement")),
                new ActionBtn("Toggle AutoWipe", false, () -> runCmd("settings toggle entitywipe")),
                new ActionBtn("Disguise Toggle", false, () -> runCmd("disguisetoggle")),

                new ActionBtn("Toggle LavaPlace", false, () -> runCmd("settings toggle lavaplace")),
                new ActionBtn("Toggle FirePlace", false, () -> runCmd("settings toggle fireplace")),
                new ActionBtn("Toggle PetProt", false, () -> runCmd("settings toggle petprotect")),
                new ActionBtn("Settings", false, () -> runCmd("settings"))
        );
        layoutGrid(x, y, w, h - (y - 44), 4, actions);
    }

    // ---------------------------------------------------------------- Tab 3: Spy & Chat

    private void buildSpyChatTab(int x, int y, int w, int h) {
        EditBox msgBox = addRenderableWidget(new EditBox(font, x, y, w, 16, Component.literal("Message / Command")));
        msgBox.setHint(Component.literal("Message for AdminChat / Announce / Say / Wildcard / GChat...").withStyle(ChatFormatting.DARK_GRAY));
        msgBox.setMaxLength(256);
        msgBox.setValue(chatInput);
        msgBox.setResponder(v -> chatInput = v);
        y += 22;

        int half = (w - 4) / 2;
        addRenderableWidget(PanelButton.of(x, y, half, 18, Component.literal("Spy Mode: " + spyMode), () -> {
            spyMode = SPY_MODES.get((SPY_MODES.indexOf(spyMode) + 1) % SPY_MODES.size());
            rebuildWidgets();
        }));
        addRenderableWidget(PanelButton.of(x + half + 4, y, w - half - 4, 18, Component.literal("Apply Mode to ALL Spies"),
                () -> runCmd("cmdspy " + spyMode + "\nsignspy " + spyMode + "\nbookspy " + spyMode + "\npotionspy " + spyMode)));
        y += 24;

        List<ActionBtn> actions = List.of(
                new ActionBtn("CmdSpy", false, () -> runCmd("cmdspy " + spyMode)),
                new ActionBtn("SignSpy", false, () -> runCmd("signspy " + spyMode)),
                new ActionBtn("BookSpy", false, () -> runCmd("bookspy " + spyMode)),
                new ActionBtn("PotionSpy", false, () -> runCmd("potionspy " + spyMode)),

                new ActionBtn("AdminChat", false, () -> runCmd(chatInput.isBlank() ? "adminchat" : "adminchat " + chatInput)),
                new ActionBtn("Announce", false, () -> runCmd("announce " + chatInput)),
                new ActionBtn("Say", false, () -> runCmd("say " + chatInput)),
                new ActionBtn("RawSay", false, () -> runCmd("rawsay " + chatInput)),

                new ActionBtn("GChat Target", false, () -> runPlayerCmd("gchat {player} " + chatInput)),
                new ActionBtn("GCmd Target", false, () -> runPlayerCmd("gcmd {player} " + chatInput)),
                new ActionBtn("Wildcard (?)", true, () -> runCmd("wildcard " + chatInput)),
                new ActionBtn("Clean Chat", false, () -> runCmd("cleanchat")),

                new ActionBtn("Banlist", false, () -> runCmd("banlist")),
                new ActionBtn("Permbanlist", false, () -> runCmd("permbanlist")),
                new ActionBtn("SAConfig List", false, () -> runCmd("saconfig list")),
                new ActionBtn("SQL Status", false, () -> runCmd("sqlstatus")),

                new ActionBtn("Invis Toggle", false, () -> runCmd("invis")),
                new ActionBtn("Invis Clear", false, () -> runCmd("invis clear")),
                new ActionBtn("Deafen", false, () -> runCmd("deafen")),
                new ActionBtn("TFM Info", false, () -> runCmd("totalfreedommod"))
        );
        layoutGrid(x, y, w, h - (y - 44), 4, actions);
    }

    // ---------------------------------------------------------------- Tab 4: All Commands

    private void buildCommandsTab(int x, int y, int w, int h) {
        int rankBtnW = 86;
        EditBox search = addRenderableWidget(new EditBox(font, x, y, w - rankBtnW - 4, 16, Component.literal("Search commands")));
        search.setHint(Component.literal("Search all " + TfmCommands.filter("", "All", "All").size() + " commands, aliases, or ranks...").withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(cmdSearch);
        search.setResponder(v -> {
            cmdSearch = v;
            refreshCommands();
        });
        String rankFilter = AdminPresets.get().getRankFilter();
        addRenderableWidget(PanelButton.of(x + w - rankBtnW, y, rankBtnW, 16,
                Component.literal("Rank: " + rankFilter), () -> {
                    int cur = TfmCommands.RANK_FILTERS.indexOf(AdminPresets.get().getRankFilter());
                    AdminPresets.get().rankFilter = TfmCommands.RANK_FILTERS.get((cur + 1) % TfmCommands.RANK_FILTERS.size());
                    AdminPresets.save();
                    rebuildWidgets();
                }).selected(!rankFilter.equals("All")));
        y += 19;

        // Category pills
        int cats = TfmCommands.CATEGORIES.size();
        int cw = (w - (cats - 1) * 2) / cats;
        for (int i = 0; i < cats; i++) {
            String cat = TfmCommands.CATEGORIES.get(i);
            int cx = x + i * (cw + 2);
            int bw = (i == cats - 1) ? (x + w - cx) : cw;
            addRenderableWidget(PanelButton.of(cx, y, bw, 14, Component.literal(cat), () -> {
                cmdCategory = cat;
                rebuildWidgets();
            }).selected(cmdCategory.equals(cat)));
        }
        y += 17;

        int listH = Math.max(40, h - 62);
        cmdList = addRenderableWidget(new PanelScrollList<>(x, y, w, listH, 32, this::renderCmdRow, (entry, idx, lx) -> {
            String filled = entry.usage()
                    .replace("{player}", AdminPresets.targetPlayer)
                    .replace("{reason}", AdminPresets.reason)
                    .replace("{duration}", AdminPresets.duration)
                    .replaceAll("\\s+", " ").trim();
            customCmd = filled;
            if (cmdBarBox != null) cmdBarBox.setValue(filled);
        }));
        refreshCommands();

        int barY = y + listH + 4;
        int fillW = 58;
        int runW = 42;
        cmdBarBox = addRenderableWidget(new EditBox(font, x, barY, w - fillW - runW - 8, 18, Component.literal("Command")));
        cmdBarBox.setMaxLength(256);
        cmdBarBox.setValue(customCmd);
        cmdBarBox.setResponder(v -> customCmd = v);
        addRenderableWidget(PanelButton.of(x + w - fillW - runW - 4, barY - 1, fillW, 20, Component.literal("Fill Chat"), () -> {
            if (!customCmd.isBlank()) ChatPrefill.prefill(minecraft, customCmd);
        }));
        addRenderableWidget(PanelButton.of(x + w - runW, barY - 1, runW, 20, Component.literal("Run"), () -> {
            if (!customCmd.isBlank()) runCmdDirect(customCmd);
        }));
    }

    private void refreshCommands() {
        if (cmdList == null) return;
        cmdList.setEntries(TfmCommands.filter(cmdSearch, cmdCategory, AdminPresets.get().getRankFilter()));
    }

    private void renderCmdRow(GuiGraphicsExtractor g, CmdEntry e, int idx, int x, int y, int w, int h, boolean hovered) {
        if (hovered) {
            hoveredCmd = e;
            g.fill(x, y, x + w, y + h, 0x28FFFFFF);
        }
        g.fill(x, y + 1, x + 2, y + h - 2, e.minRank().color);
        String badge = "[" + e.minRank().label + "]";
        int bw = font.width(badge);
        String title = "/" + e.name() + (e.aliases().isEmpty() ? "" : " (" + e.aliases() + ")") + " - " + e.category();
        g.text(font, PanelButton.ellipsize(font, title, w - bw - 14), x + 6, y + 2, PanelButton.ACCENT);
        g.text(font, badge, x + w - bw - 4, y + 2, e.minRank().color);
        g.text(font, PanelButton.ellipsize(font, e.syntax(), w - 10), x + 6, y + 12, 0xFF7CC8FF);
        g.text(font, PanelButton.ellipsize(font, e.desc(), w - 10), x + 6, y + 22, PanelButton.TEXT_MUTED);
    }

    // ---------------------------------------------------------------- Tab 5: Programmable Macros

    private void buildMacrosTab(int x, int y, int w, int h) {
        int listW = Math.max(120, w / 2 - 4);
        int edX = x + listW + 8;
        int edW = w - listW - 8;

        macroList = addRenderableWidget(new PanelScrollList<>(x, y, listW, h - 22, 22, this::renderMacroRow, (m, idx, lx) -> {
            if (lx >= listW - 42) {
                editingMacroIndex = idx;
                editMacroName = m.name != null ? m.name : "";
                editMacroCommands = m.commands != null ? m.commands : "";
                editMacroNeedsPlayer = m.needsPlayer;
                editMacroConfirm = m.confirm;
                rebuildWidgets();
            } else {
                if (m.needsPlayer && AdminPresets.targetPlayer.isBlank()) {
                    showError("Select a player first");
                    return;
                }
                if (m.confirm) runConfirmed("macro:" + idx, () -> runCmd(m.commands));
                else runCmd(m.commands);
            }
        }));
        macroList.setEntries(new ArrayList<>(AdminPresets.get().macros));

        int halfList = (listW - 4) / 2;
        addRenderableWidget(PanelButton.of(x, y + h - 18, halfList, 18, Component.literal("+ New"), () -> {
            editingMacroIndex = -1;
            editMacroName = "New Action";
            editMacroCommands = "say Hello {player}";
            editMacroNeedsPlayer = false;
            editMacroConfirm = false;
            rebuildWidgets();
        }));
        addRenderableWidget(PanelButton.of(x + halfList + 4, y + h - 18, listW - halfList - 4, 18, Component.literal("Reset"), () ->
                runConfirmed("reset_macros", () -> {
                    AdminPresets.resetDefaults();
                    editingMacroIndex = -1;
                    showOk(Component.literal("Macros reset to defaults"));
                    rebuildWidgets();
                })));

        EditBox nameBox = addRenderableWidget(new EditBox(font, edX, y, edW, 16, Component.literal("Macro Name")));
        nameBox.setHint(Component.literal("Button label...").withStyle(ChatFormatting.DARK_GRAY));
        nameBox.setMaxLength(64);
        nameBox.setValue(editMacroName);
        nameBox.setResponder(v -> editMacroName = v);

        int cmdH = Math.max(46, h - 82);
        MultiLineEditBox cmdsBox = addRenderableWidget(MultiLineEditBox.builder().setX(edX).setY(y + 20).build(font, edW, cmdH, Component.literal("Commands")));
        cmdsBox.setCharacterLimit(4096);
        cmdsBox.setValue(editMacroCommands);
        cmdsBox.setValueListener(v -> editMacroCommands = v);

        int ty = y + 24 + cmdH;
        int halfEd = (edW - 4) / 2;
        addRenderableWidget(PanelButton.of(edX, ty, halfEd, 18,
                Component.literal("Needs Player: " + (editMacroNeedsPlayer ? "ON" : "OFF")), () -> {
            editMacroNeedsPlayer = !editMacroNeedsPlayer;
            rebuildWidgets();
        }).selected(editMacroNeedsPlayer));
        addRenderableWidget(PanelButton.of(edX + halfEd + 4, ty, edW - halfEd - 4, 18,
                Component.literal("Confirm: " + (editMacroConfirm ? "ON" : "OFF")), () -> {
            editMacroConfirm = !editMacroConfirm;
            rebuildWidgets();
        }).selected(editMacroConfirm));

        int by = ty + 22;
        int btnW = (edW - 8) / 3;
        addRenderableWidget(PanelButton.of(edX, by, btnW, 18, Component.literal("Save"), this::saveMacro));
        addRenderableWidget(PanelButton.of(edX + btnW + 4, by, btnW, 18, Component.literal("Test Run"), () -> {
            if (!editMacroCommands.isBlank()) runCmd(editMacroCommands);
        }));
        addRenderableWidget(PanelButton.of(edX + (btnW + 4) * 2, by, edW - (btnW + 4) * 2, 18, Component.literal("Delete"), this::deleteMacro).danger(true));
    }

    private void saveMacro() {
        if (editMacroName.isBlank() || editMacroCommands.isBlank()) {
            showError("Enter a name and at least one command");
            return;
        }
        List<Macro> list = AdminPresets.get().macros;
        Macro m = new Macro(editMacroName.trim(), editMacroCommands.trim(), editMacroNeedsPlayer, editMacroConfirm);
        if (editingMacroIndex >= 0 && editingMacroIndex < list.size()) list.set(editingMacroIndex, m);
        else {
            list.add(m);
            editingMacroIndex = list.size() - 1;
        }
        AdminPresets.save();
        showOk(Component.literal("Saved macro: " + m.name));
        rebuildWidgets();
    }

    private void deleteMacro() {
        List<Macro> list = AdminPresets.get().macros;
        if (editingMacroIndex >= 0 && editingMacroIndex < list.size()) {
            String removed = list.remove(editingMacroIndex).name;
            editingMacroIndex = -1;
            AdminPresets.save();
            showOk(Component.literal("Deleted macro: " + removed));
            rebuildWidgets();
        }
    }

    private void renderMacroRow(GuiGraphicsExtractor g, Macro m, int idx, int x, int y, int w, int h, boolean hovered) {
        if (idx == editingMacroIndex) g.fill(x, y, x + w, y + h, 0x45FFB347);
        else if (hovered) g.fill(x, y, x + w, y + h, 0x28FFFFFF);
        String prefix = m.confirm ? "[!] " : "";
        g.text(font, PanelButton.ellipsize(font, prefix + m.name, w - 46), x + 4, y + 2, PanelButton.TEXT_PRIMARY);
        String firstLine = m.commands != null ? m.commands.replace('\n', ';') : "";
        g.text(font, PanelButton.ellipsize(font, firstLine, w - 46), x + 4, y + 12, PanelButton.TEXT_MUTED);
        g.text(font, "Edit", x + w - 28, y + 7, PanelButton.ACCENT);
    }

    // ---------------------------------------------------------------- Tab 6: Live Feed

    private void buildLiveFeedTab(int x, int y, int w, int h) {
        String[] filterNames = {"All", "Server/TFM", "Chat"};
        int filterW = 76;
        int clearW = 48;
        EditBox search = addRenderableWidget(new EditBox(font, x, y, w - filterW - clearW - 8, 16, Component.literal("Filter feed")));
        search.setHint(Component.literal("Filter chat & server output...").withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(feedSearch);
        search.setResponder(v -> {
            feedSearch = v;
            refreshFeed(true);
        });
        addRenderableWidget(PanelButton.of(x + w - filterW - clearW - 4, y - 1, filterW, 18,
                Component.literal(filterNames[feedFilter]), () -> {
            feedFilter = (feedFilter + 1) % filterNames.length;
            rebuildWidgets();
        }));
        addRenderableWidget(PanelButton.of(x + w - clearW, y - 1, clearW, 18, Component.literal("Clear"), () -> {
            ServerFeed.clear();
            refreshFeed(true);
        }).danger(true));
        y += 20;

        int listH = Math.max(50, h - 44);
        feedList = addRenderableWidget(new PanelScrollList<>(x, y, w, listH, 12, this::renderFeedRow, (e, i, lx) -> {
            minecraft.keyboardHandler.setClipboard(e.plain());
            showOk(Component.literal("Copied line to clipboard"));
        }));
        refreshFeed(true);

        int barY = y + listH + 4;
        EditBox box = addRenderableWidget(new EditBox(font, x, barY, w - 54, 18, Component.literal("Run command or chat")));
        box.setHint(Component.literal("/command or chat message...").withStyle(ChatFormatting.DARK_GRAY));
        box.setMaxLength(256);
        box.setValue(feedCmdInput);
        box.setResponder(v -> feedCmdInput = v);
        addRenderableWidget(PanelButton.of(x + w - 50, barY - 1, 50, 20, Component.literal("Send"), () -> {
            String s = feedCmdInput.trim();
            if (s.isEmpty() || minecraft.getConnection() == null) return;
            if (s.startsWith("/")) {
                runCmdDirect(s);
            } else {
                minecraft.getConnection().sendChat(s);
                showOk(Component.literal("Sent chat"));
            }
            feedCmdInput = "";
            box.setValue("");
        }));
    }

    private void refreshFeed(boolean force) {
        if (feedList == null) return;
        List<ServerFeed.Entry> all = ServerFeed.snapshot();
        String topKey = all.isEmpty() ? "" : all.getFirst().time() + "|" + all.getFirst().plain();
        if (!force && all.size() == lastFeedSize && topKey.equals(lastFeedTop)) return;
        lastFeedSize = all.size();
        lastFeedTop = topKey;
        String q = activeTab == 6 ? feedSearch.toLowerCase(Locale.ROOT).trim() : "";
        int mode = activeTab == 6 ? feedFilter : 0;
        List<ServerFeed.Entry> out = new ArrayList<>();
        for (ServerFeed.Entry e : all) {
            if (mode == 1 && e.playerChat()) continue;
            if (mode == 2 && !e.playerChat()) continue;
            if (!q.isEmpty() && !e.plain().toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(e);
        }
        feedList.setEntries(out);
    }

    private void renderFeedRow(GuiGraphicsExtractor g, ServerFeed.Entry e, int idx, int x, int y, int w, int h, boolean hovered) {
        if (hovered) g.fill(x, y, x + w, y + h, 0x24FFFFFF);
        String ts = "[" + e.time() + "] ";
        int tsW = font.width(ts);
        g.text(font, ts, x + 2, y + 2, PanelButton.TEXT_MUTED);
        var trimmed = net.minecraft.locale.Language.getInstance().getVisualOrder(font.substrByWidth(e.message(), Math.max(10, w - tsW - 6)));
        g.text(font, trimmed, x + 2 + tsW, y + 2, 0xFFFFFFFF);
    }

    // ---------------------------------------------------------------- Tab 7: Punishment History (/ph)

    private void buildHistoryTab(int x, int y, int w, int h) {
        PunishmentHistoryStore.Snapshot snap = PunishmentHistoryStore.snapshot();
        int btnH = 16;
        int navW = 46;
        int pageInfoW = 68;
        int fetchW = Math.max(80, w - navW * 2 - pageInfoW - 12);

        String fetchLbl = AdminPresets.targetPlayer.isBlank()
                ? "Fetch /ph (pick target)"
                : ("Fetch /ph " + AdminPresets.targetPlayer);
        addRenderableWidget(PanelButton.of(x, y, fetchW, btnH, Component.literal(fetchLbl), () -> {
            selectedPhIdx = -1;
            if (AdminPresets.targetPlayer.isBlank()) {
                showError("Select a player or enter a name/IP first");
                return;
            }
            runCmdDirect("ph {player} 1");
        }));

        int px = x + fetchW + 4;
        addRenderableWidget(PanelButton.of(px, y, navW, btnH, Component.literal("< Prev"), () -> {
            PunishmentHistoryStore.Snapshot s = PunishmentHistoryStore.snapshot();
            if (s.page() > 1 && !s.target().isEmpty()) {
                selectedPhIdx = -1;
                runCmdDirect("ph " + s.target() + " " + (s.page() - 1));
            }
        }));
        addRenderableWidget(PanelButton.of(px + navW + 4, y, pageInfoW, btnH,
                Component.literal("Page " + snap.page() + "/" + snap.totalPages()), () -> {
                    PunishmentHistoryStore.Snapshot s = PunishmentHistoryStore.snapshot();
                    if (!s.target().isEmpty()) runCmdDirect("ph " + s.target() + " " + s.page());
                }));
        addRenderableWidget(PanelButton.of(x + w - navW, y, navW, btnH, Component.literal("Next >"), () -> {
            PunishmentHistoryStore.Snapshot s = PunishmentHistoryStore.snapshot();
            if (s.page() < s.totalPages() && !s.target().isEmpty()) {
                selectedPhIdx = -1;
                runCmdDirect("ph " + s.target() + " " + (s.page() + 1));
            }
        }));
        y += 20;

        int detailH = 44;
        int listH = Math.max(40, h - 20 - detailH - 4);
        phList = addRenderableWidget(new PanelScrollList<>(x, y, w, listH, 22, this::renderPhRow, (entry, idx, lx) -> {
            selectedPhIdx = idx;
            String summary = "#" + entry.number() + " " + entry.type() + " " + entry.target()
                    + " by " + entry.actor() + " (" + entry.appliedRaw() + ") " + entry.reason();
            minecraft.keyboardHandler.setClipboard(summary.trim());
            showOk(Component.literal("Selected & copied entry #" + entry.number()));
        }));
        refreshPh(true);
    }

    private void refreshPh(boolean force) {
        if (phList == null) return;
        PunishmentHistoryStore.Snapshot snap = PunishmentHistoryStore.snapshot();
        if (!force && snap.updatedMs() == lastPhUpdated) return;
        lastPhUpdated = snap.updatedMs();
        phList.setEntries(snap.entries());
    }

    private void renderPhRow(GuiGraphicsExtractor g, PunishmentHistoryStore.Entry e, int idx, int x, int y, int w, int h, boolean hovered) {
        boolean sel = (idx == selectedPhIdx);
        if (sel) g.fill(x, y, x + w, y + h, 0x55FFB347);
        else if (hovered) g.fill(x, y, x + w, y + h, 0x24FFFFFF);
        int tCol = PunishmentHistoryStore.typeColor(e.type());
        g.fill(x, y + 1, x + 2, y + h - 1, tCol);

        String top = "#" + e.number() + " " + e.type() + "  by " + e.actor() + "  (" + e.appliedRelative() + ")";
        g.text(font, PanelButton.ellipsize(font, top, w - 8), x + 6, y + 2, tCol);
        String bottom = (e.reason().isEmpty() ? "(no reason)" : e.reason())
                + (e.expiresRelative().equals("Never") ? "" : "  | Exp: " + e.expiresRelative());
        g.text(font, PanelButton.ellipsize(font, bottom, w - 8), x + 6, y + 12, PanelButton.TEXT_MUTED);
    }

    // ---------------------------------------------------------------- Tab 8: Knockback guard, reports, reactions, shop

    private void buildExtrasTab(int x, int y, int w, int h) {
        String guard = ExpelGuard.mode();
        int half = (w - 4) / 2;
        boolean crashGuard = CrashGuard.enabled();
        addRenderableWidget(PanelButton.of(x + half + 4, y, w - half - 4, 18, Component.literal("Crash + Rotate Guard: " + (crashGuard ? "ON" : "OFF")), () -> {
            CrashGuard.toggle();
            rebuildWidgets();
        }).selected(crashGuard)).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "/crash can't freeze or crash your game, on any server.\n"
                        + "/rotate can't turn your view on tfreedom.org, also not your own. Teleports still work.")));
        PanelButton guardButton = addRenderableWidget(PanelButton.of(x, y, half, 18, Component.literal(switch (guard) {
            case "expel" -> "Knockback Guard: EXPEL";
            case "all" -> "Knockback Guard: ALL";
            default -> "Knockback Guard: OFF";
        }), () -> {
            ExpelGuard.cycle();
            rebuildWidgets();
        }).selected(!guard.equals("off")));
        guardButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "EXPEL: /expel and the clownfish can't push you or stop you flying.\n"
                        + "ALL: nothing pushes you, which also breaks jumppads, /orbit and the grappling hook.\n"
                        + "Works on tfreedom.org. A key can be set in Controls.")));
        y += 22;

        AdminPresets.Data data = AdminPresets.get();
        addRenderableWidget(PanelButton.of(x, y, w, 18, Component.literal("Chat Suggestions: " + (data.suggestionsOnTab ? "ON TAB" : "WHILE TYPING")), () -> {
            data.suggestionsOnTab = !data.suggestionsOnTab;
            AdminPresets.save();
            rebuildWidgets();
        }).selected(data.suggestionsOnTab)).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "ON TAB: the list in chat opens when you press Tab.\nWHILE TYPING: it pops up by itself, like in the normal game.")));

        // What the TF Admin Toolkit tab shows, if it's there.
        if (Toolkit.hasTab()) {
            y += 22;
            addRenderableWidget(PanelButton.of(x, y, half, 18, Component.literal("Toolkit Kits: " + (data.toolkitKits ? "SHOWN" : "HIDDEN")), () -> {
                Toolkit.toggleKits();
                rebuildWidgets();
            }).selected(data.toolkitKits)).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "The shulker boxes with sets of tools in the TF Admin Toolkit tab.")));
            addRenderableWidget(PanelButton.of(x + half + 4, y, w - half - 4, 18, Component.literal("Single Signs: " + switch (data.singleSigns) {
                case "front" -> "FRONT ONLY";
                case "hidden" -> "HIDDEN";
                case null, default -> "BOTH SIDES";
            }), () -> {
                Toolkit.nextSingleSigns();
                rebuildWidgets();
            }).selected(!"both".equals(data.singleSigns))).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "The signs in the TF Admin Toolkit tab that you place one by one.\n"
                            + "BOTH SIDES: the text is on the front and the back.\nFRONT ONLY: the back stays empty.\n"
                            + "HIDDEN: the tab only has the sign walls and two signs: use /report, and don't answer creeps.")));
        }
        y += 24;

        // Show or hide each chat panel.
        // Item Binds, not a panel, at the end of the row.
        int third = (w - 92) / 3;
        panelToggle(x, y, third, "TFM Macros", data.overlayEnabled, () -> data.overlayEnabled = !data.overlayEnabled);
        panelToggle(x + third + 4, y, third, "PH", data.phHudEnabled, () -> data.phHudEnabled = !data.phHudEnabled);
        panelToggle(x + (third + 4) * 2, y, third, "Sign Spy", data.signBookOverlayEnabled,
                () -> data.signBookOverlayEnabled = !data.signBookOverlayEnabled);
        addRenderableWidget(PanelButton.of(x + w - 80, y, 80, 18, Component.literal("Item Binds"), () -> minecraft.gui.setScreen(new ItemBindScreen(this))))
                .setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Choose what the item you're holding does when you hit, use, place or break with it")));
        y += 24;

        List<ActionBtn> actions = List.of(
                new ActionBtn("Shush (toggle)", false, () -> runPlayerCmd("shush {player}")),
                // Always asks twice: it can't be undone, and there is nothing to type into chat first.
                new ActionBtn("Clear All Reports", false, () -> runConfirmed(activeTab + ":Clear All Reports", () -> showOk(ReportCleaner.toggle()))),
                new ActionBtn("Report List", false, () -> runCmd("report list")),
                new ActionBtn("Reports: Target", false, () -> runPlayerCmd("report list {player}")),
                new ActionBtn("Handle Report", false, () -> runPlayerCmd("report handle {player}")),

                new ActionBtn("React Ban", false, () -> runPlayerCmd("reaction blacklist add {player}")),
                new ActionBtn("React Unban", false, () -> runPlayerCmd("reaction blacklist remove {player}")),
                new ActionBtn("React Banlist", false, () -> runCmd("reaction blacklist list")),
                new ActionBtn("React Sound", false, () -> runCmd("reaction toggle sound")),

                new ActionBtn("React Title Bar", false, () -> runCmd("reaction toggle title_bar")),
                new ActionBtn("GravGun Release", false, () -> runPlayerCmd("gravitygun release {player}")),
                new ActionBtn("GravGun Opt In", false, () -> runCmd("gravitygun optin")),
                new ActionBtn("GravGun Opt Out", false, () -> runCmd("gravitygun optout")),

                new ActionBtn("Shop", false, () -> runCmd("shop")),
                new ActionBtn("My Wallet", false, () -> runCmd("wallet")),
                new ActionBtn("Target Wallet", false, () -> runPlayerCmd("wallet {player}")),
                new ActionBtn("Baltop", false, () -> runCmd("baltop")),

                new ActionBtn("Pay Target...", false, () -> ChatPrefill.prefill(minecraft, "pay {player} ")),
                new ActionBtn("Coinflip...", false, () -> ChatPrefill.prefill(minecraft, "coinflip heads ")),
                new ActionBtn("Login Messages", false, () -> runCmd("loginmessages")),
                new ActionBtn("Portal Gun", false, () -> runCmd("portalgun")),

                new ActionBtn("Portal Gun Menu", false, () -> runCmd("portalgun menu")),
                new ActionBtn("Gravity Gun", false, () -> runCmd("gravitygun")),
                new ActionBtn("Grappling Hook", false, () -> runCmd("grapplinghook")),
                new ActionBtn("Chicken Launcher", false, () -> runCmd("chickenlauncher")),

                new ActionBtn("Paint Bomb", false, () -> runCmd("paintbomb")),
                new ActionBtn("Fire Ball", false, () -> runCmd("fireball")),
                new ActionBtn("Rideable Pearl", false, () -> runCmd("rideablepearl")),
                new ActionBtn("Torrent Whistle", false, () -> runCmd("torrentwhistle")),

                new ActionBtn("Architect Ruler", false, () -> runCmd("architectsruler")),
                new ActionBtn("Disco Armour", false, () -> runCmd("discoarmour")),
                new ActionBtn("Expel", false, () -> runCmd("expel")),
                new ActionBtn("Orbit Target", false, () -> runPlayerCmd("orbit {player}"))
        );
        layoutGrid(x, y, w, h - (y - 44), 4, actions);
    }

    private void panelToggle(int x, int y, int w, String name, boolean on, Runnable flip) {
        addRenderableWidget(PanelButton.of(x, y, w, 18, Component.literal(name + ": " + (on ? "SHOWN" : "HIDDEN")), () -> {
            flip.run();
            AdminPresets.save();
            rebuildWidgets();
        }).selected(on));
    }

    // ---------------------------------------------------------------- Grid & execution

    private record ActionBtn(String label, boolean confirm, Runnable action) {
    }

    private void layoutGrid(int x, int y, int w, int availH, int cols, List<ActionBtn> buttons) {
        boolean fillMode = AdminPresets.get().isPrefillMode();
        List<PanelButtonGrid.Item> items = new ArrayList<>(buttons.size());
        for (ActionBtn b : buttons) {
            String key = activeTab + ":" + b.label();
            boolean armed = key.equals(armedKey) && System.currentTimeMillis() < armedUntil;
            String label = armed ? "Confirm?" : b.label();
            items.add(new PanelButtonGrid.Item(label, armed, b.confirm(), () -> {
                if (b.confirm() && !fillMode) runConfirmed(key, b.action());
                else b.action().run();
            }));
        }
        addRenderableWidget(new PanelButtonGrid(x, y, w, Math.max(40, availH), cols, items));
    }

    private void runConfirmed(String key, Runnable action) {
        long now = System.currentTimeMillis();
        if (key.equals(armedKey) && now < armedUntil) {
            armedKey = null;
            action.run();
            rebuildWidgets();
        } else {
            armedKey = key;
            armedUntil = now + 3500L;
            showOk(Component.literal("Click again within 3s to confirm"));
            rebuildWidgets();
        }
    }

    private void runPlayerCmd(String script) {
        if (AdminPresets.get().isPrefillMode()) {
            ChatPrefill.prefill(minecraft, script);
            return;
        }
        if (AdminPresets.targetPlayer.isBlank()) {
            showError("Select a player or enter a name/IP first");
            return;
        }
        if (AdminPresets.missesIp(script)) {
            showError("Their IP isn't known yet. Use Find IP first");
            return;
        }
        runCmdDirect(script);
    }

    private void runCmd(String script) {
        if (AdminPresets.get().isPrefillMode()) {
            ChatPrefill.prefill(minecraft, script);
            return;
        }
        runCmdDirect(script);
    }

    private void runCmdDirect(String script) {
        int count = AdminPresets.run(minecraft, script, AdminPresets.targetPlayer, AdminPresets.reason,
                AdminPresets.duration, AdminPresets.coTime, AdminPresets.coRadius);
        showOk(AdminPresets.statusMessage(count));
    }

    @Override
    protected void extractScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        refreshFeed(false);
        refreshPh(false);
        if (System.currentTimeMillis() - playersRefreshed > 1000L) {
            // Players join and leave while the panel is open.
            playersRefreshed = System.currentTimeMillis();
            refreshPlayers();
        }
        g.fillGradient(0, 0, width, height, 0xD80E1113, 0xE61D2020);
        g.fillGradient(0, 0, width, Math.min(48, height / 4), 0x22FFB347, 0x00FFB347);
        hoveredCmd = null;
        extractWidgets(g, mouseX, mouseY, partialTick);
        if (activeTab == 4 && hoveredCmd != null) {
            List<String> lines = new ArrayList<>();
            lines.add(hoveredCmd.syntax());
            lines.addAll(hoveredCmd.argHelp());
            int maxW = 0;
            for (String s : lines) maxW = Math.max(maxW, font.width(s));
            int tw = Math.min(280, maxW + 10);
            int th = lines.size() * 10 + 8;
            int tx = Math.clamp(mouseX + 10, 4, Math.max(4, width - tw - 4));
            int ty = Math.clamp(mouseY - th - 4, 4, Math.max(4, height - th - 4));
            g.fill(tx, ty, tx + tw, ty + th, 0xF5101417);
            g.outline(tx, ty, tw, th, PanelButton.ACCENT);
            for (int i = 0; i < lines.size(); i++) {
                g.text(font, PanelButton.ellipsize(font, lines.get(i), tw - 8), tx + 5, ty + 4 + i * 10,
                        i == 0 ? 0xFF7CC8FF : PanelButton.TEXT_PRIMARY);
            }
        }
        g.text(font, title, 8, 6, PanelButton.ACCENT);

        int sideW = Math.min(144, Math.max(114, width / 4));
        String knownIp = IntelStore.ipFor(AdminPresets.targetPlayer);
        boolean showIp = !knownIp.isEmpty() && !knownIp.equals(AdminPresets.targetPlayer);
        int smites = PunishmentLog.smites(AdminPresets.targetPlayer);
        int infoX = 6;
        if (smites > 0) {
            String count = "Smites " + smites + "/" + PunishmentLog.LIMIT;
            g.text(font, count, infoX, height - 38, smites >= PunishmentLog.LIMIT ? PanelButton.DANGER : 0xFFFFE066);
            infoX += font.width(count) + 6;
        }
        if (showIp) {
            g.text(font, PanelButton.ellipsize(font, (smites > 0 ? "" : "IP: ") + knownIp, sideW + 6 - infoX), infoX, height - 38, 0xFF7CC8FF);
        }

        String last = AdminPresets.lastCommand();
        int mainX = sideW + 14;
        if (activeTab == 7) {
            int mainW = width - mainX - 6;
            int miniFeedH = showMiniFeed ? Math.min(64, Math.max(44, height / 5)) : 0;
            int bodyH = height - 44 - 24 - (miniFeedH > 0 ? miniFeedH + 4 : 0);
            int dy = 44 + bodyH - 44;
            g.fill(mainX, dy, mainX + mainW, dy + 44, 0xE8101417);
            g.outline(mainX, dy, mainW, 44, PanelButton.BORDER);
            PunishmentHistoryStore.Snapshot snap = PunishmentHistoryStore.snapshot();
            if (!snap.error().isEmpty()) {
                g.text(font, PanelButton.ellipsize(font, snap.error(), mainW - 8), mainX + 4, dy + 4, PanelButton.DANGER);
            } else if (selectedPhIdx >= 0 && selectedPhIdx < snap.entries().size()) {
                PunishmentHistoryStore.Entry e = snap.entries().get(selectedPhIdx);
                g.text(font, PanelButton.ellipsize(font, e.type() + " -> " + e.target() + " | By: " + e.actor() + (e.source().isEmpty() ? "" : " | Src: " + e.source()), mainW - 8),
                        mainX + 4, dy + 4, PunishmentHistoryStore.typeColor(e.type()));
                g.text(font, PanelButton.ellipsize(font, "Applied: " + e.appliedRelative() + " (" + e.appliedRaw() + ")  |  Expires: " + e.expiresRelative() + " (" + e.expiresRaw() + ")", mainW - 8),
                        mainX + 4, dy + 15, PanelButton.TEXT_PRIMARY);
                g.text(font, PanelButton.ellipsize(font, "Reason: " + (e.reason().isEmpty() ? "(none)" : e.reason()), mainW - 8),
                        mainX + 4, dy + 26, PanelButton.ACCENT_HOVER);
            } else if (snap.empty()) {
                g.text(font, "No punishment history found for " + snap.target(), mainX + 4, dy + 16, PanelButton.TEXT_MUTED);
            } else if (snap.updatedMs() == 0L) {
                g.text(font, "Click 'Fetch /ph' or run /ph <player> to load punishment history into this GUI.", mainX + 4, dy + 16, PanelButton.TEXT_MUTED);
            } else {
                g.text(font, "History for " + snap.target() + " (" + snap.entries().size() + " entries on page " + snap.page() + "/" + snap.totalPages() + ") - click a row for full details.", mainX + 4, dy + 16, PanelButton.TEXT_MUTED);
            }
        }
        if (!last.isEmpty()) {
            g.text(font, PanelButton.ellipsize(font, "Last: " + last, width - mainX - 8), mainX, height - 16, PanelButton.TEXT_MUTED);
        }
        if (activeTab == 5) {
            int mainW = width - mainX - 6;
            int listW = Math.max(120, mainW / 2 - 4);
            int edX = mainX + listW + 8;
            int edW = mainW - listW - 8;
            g.text(font, PanelButton.ellipsize(font, "Vars: {player} {reason} {duration} {time} {radius} {self}", edW),
                    edX, height - 26, PanelButton.TEXT_MUTED);
        }
        if (!status.getString().isEmpty() && System.currentTimeMillis() < statusUntil) {
            int sw = font.width(status);
            int sy = height - 34;
            g.fill(width / 2 - sw / 2 - 4, sy - 2, width / 2 + sw / 2 + 4, sy + 10, 0xD0000000);
            g.centeredText(font, status, width / 2, sy, statusColor);
        }
    }
}
