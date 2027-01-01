package tfmadminpanel.ui;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.SnbtPrinterTagVisitor;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.ItemBinds;
import tfmadminpanel.ItemBinds.Bind;
import tfmadminpanel.ItemBinds.Scope;
import tfmadminpanel.ItemBinds.Trigger;
import tfmadminpanel.ItemBinds.Variable;
import tfmadminpanel.compat.CompatScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Edits what the held item does when you hit, use, place or break with it, with buttons or as text.
 * Nothing changes until Save, which puts the binds on the item or keeps them on this computer.
 */
public class ItemBindScreen extends CompatScreen {
    private static final int[] COOLDOWNS = {0, 250, 600, 1000, 2000, 5000};
    private static final List<String> SNEAK = List.of("any", "yes", "no");
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z0-9]+)}");

    /** Gap around the window, height of its title bar, where things start inside it, and how far up the bottom buttons are. */
    private static final int EDGE = 3;
    private static final int HEAD = 19;
    private static final int PAD = EDGE + 4;
    private static final int BAR = 24;

    private record Template(String name, Bind bind) {
    }

    /** What the list on the left shows. */
    private enum Pane {BINDS, IDEAS, TRIGGERS}

    private static final List<Template> TEMPLATES = List.of(
            new Template("Ban hammer", Bind.of(Trigger.HIT_PLAYER, "/gtfo {player} {reason}")),
            new Template("Ban, type the reason", prefill(Trigger.HIT_PLAYER, "/gtfo {player}")),
            new Template("Message a player", prefill(Trigger.USE_PLAYER, "/msg {player}")),
            new Template("Start chat with a prefix", prefill(Trigger.USE_AIR, "chat: [Staff]")),
            new Template("Smite stick", Bind.of(Trigger.HIT_PLAYER, "/smite {player}")),
            new Template("Teleport to player", Bind.of(Trigger.USE_PLAYER, "/tpo {player}")),
            new Template("Open inventory", Bind.of(Trigger.USE_PLAYER, "/openinv {player}")),
            new Template("Look up all their IPs", Bind.of(Trigger.USE_PLAYER, "@smartph")),
            new Template("Pickpocket 10 coins", Bind.of(Trigger.HIT_PLAYER, "@pickpocket 10 {player}")),
            new Template("Pickpocket the whole wallet", Bind.of(Trigger.HIT_PLAYER, "@pickpocket all {player}")),
            new Template("Remove mob", Bind.of(Trigger.HIT_ENTITY, "/kill {uuid}")),
            new Template("Teleport to block", Bind.of(Trigger.USE_BLOCK, "/tppos {bx} {by} {bz}")),
            new Template("Copy block position", Bind.of(Trigger.HIT_BLOCK, "@copy {bx} {by} {bz}")),
            new Template("Swap placed block", Bind.of(Trigger.PLACE_BLOCK, "/setblock {bx} {by} {bz} minecraft:gold_block")),
            new Template("Put block back", Bind.of(Trigger.BREAK_BLOCK, "/setblock {bx} {by} {bz} {block}")),
            new Template("Heal on click", Bind.of(Trigger.USE_AIR, "/heal")),
            new Template("Countdown in chat", Bind.of(Trigger.USE_AIR, "chat: 3", "wait 1s", "chat: 2", "wait 1s", "chat: 1", "wait 1s", "chat: Go!")));

    private static Bind prefill(Trigger trigger, String action) {
        Bind bind = Bind.of(trigger, action);
        bind.fill = true;
        return bind;
    }

    private final @Nullable Screen parent;
    private ItemStack item = ItemStack.EMPTY;
    private boolean loaded;
    /** The item's own name, or null if it only has the usual one. */
    private @Nullable String name;
    private Scope scope = Scope.TYPE;
    /** Takes the item with its binds, when it isn't the one in the hand. */
    private @Nullable Consumer<ItemStack> editor;
    /** If the item isn't in the hand and nothing takes it back, so only this computer can keep the binds. */
    private boolean fixedItem;
    private List<Bind> binds = new ArrayList<>();
    private int selected;
    private boolean raw;
    private Pane pane = Pane.BINDS;
    /** If the item came with binds that don't run until they're saved here. */
    private boolean blocked;
    private boolean changed;
    private String rawText = "";

    private final List<EditBox> actionBoxes = new ArrayList<>();
    private int lastAction;
    /** Puts the cursor in the first action once the widgets are there. */
    private boolean focusAction;
    /** First action shown, when they don't all fit. */
    private int actionOffset;
    private String actionsLabel = "";
    private int labelX, actionsLabelY, variablesLabelY;
    /** Where the buttons in the title bar start, so the title stops before them. */
    private int headerLeft;
    /** Frame of the text area, when the binds are shown as text. */
    private @Nullable PanelArea textFrame;

    private Component status = Component.empty();
    private int statusColor;
    private long statusUntil;

    public ItemBindScreen(@Nullable Screen parent) {
        super(Component.translatable("gui.tfmadminpanel.binds"));
        this.parent = parent;
    }

    /** For an item that isn't in the hand. Older versions of Infinity Item Editor open the item being edited with this. */
    public ItemBindScreen(@Nullable Screen parent, ItemStack stack) {
        this(parent);
        fixedItem = true;
        load(stack);
    }

    /** For an item being edited somewhere else, such as in Infinity Item Editor, which gets the bound item back. */
    public ItemBindScreen(@Nullable Screen parent, ItemStack stack, Consumer<ItemStack> editor) {
        this(parent);
        this.editor = editor;
        load(stack);
    }

    /** If the binds can go on the item itself. */
    private boolean canBeOnItem() {
        return editor != null || !fixedItem && ItemBinds.canChangeHeld();
    }

    private void load(ItemStack stack) {
        loaded = true;
        item = stack.copy();
        name = item.isEmpty() ? null : ItemBinds.nameOf(item);
        ItemBinds.Found found = ItemBinds.find(item);
        Scope usual = canBeOnItem() ? Scope.ITEM : name != null ? Scope.NAME : Scope.TYPE;
        scope = switch (found.source()) {
            case ID -> Scope.ID;
            case NAME -> Scope.NAME;
            case TYPE -> Scope.TYPE;
            case ITEM, NONE -> usual;
        };
        blocked = !ItemBinds.mayRun(found);
        load(found.binds());
        // Ready to type a command. Left empty, it isn't saved.
        if (binds.isEmpty()) {
            binds.add(Bind.of(Trigger.HIT_PLAYER, ""));
            focusAction = true;
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void show(String text, boolean ok) {
        status = Component.literal(text);
        statusColor = ok ? 0xFF72D879 : PanelButton.DANGER;
        statusUntil = System.currentTimeMillis() + 5000L;
    }

    private void load(List<Bind> from) {
        binds = new ArrayList<>();
        for (Bind bind : from) binds.add(bind.copy());
        selected = 0;
    }

    /** The binds that do something. */
    private List<Bind> kept() {
        List<Bind> kept = new ArrayList<>();
        for (Bind bind : binds) if (bind.actions.stream().anyMatch(a -> !a.isBlank())) kept.add(bind);
        return kept;
    }

    /** The binds as text, in the form older versions put on items, so either can be pasted. */
    private CompoundTag asTag() {
        CompoundTag tag = new CompoundTag();
        ItemBinds.write(tag, kept());
        return tag;
    }

    // ---------------------------------------------------------------- widgets

    @Override
    protected void init() {
        if (!loaded && minecraft.player != null) load(minecraft.player.getMainHandItem());
        actionBoxes.clear();
        textFrame = null;
        int barY = height - BAR;
        headerLeft = width - PAD;
        addRenderableWidget(PanelButton.of(width - PAD - 46, barY, 46, 18, Component.literal("Close"), this::onClose));
        if (item.isEmpty()) return;

        // In the title bar: the two ways to see the binds.
        headerLeft = width - EDGE - 3 - 46 - 3 - 46;
        addRenderableWidget(PanelButton.of(headerLeft, EDGE + 3, 46, 13, Component.literal("Binds"), () -> setRaw(false)).selected(!raw))
                .setTooltip(Tooltip.create(Component.literal("Edit the binds with buttons")));
        addRenderableWidget(PanelButton.of(headerLeft + 49, EDGE + 3, 46, 13, Component.literal("Text"), () -> setRaw(true)).selected(raw))
                .setTooltip(Tooltip.create(Component.literal("All binds as text, to edit or share")));

        PanelButton save = addRenderableWidget(PanelButton.of(PAD, barY, 46, 18, Component.literal("Save"), this::save)).selected(changed || blocked);
        save.setTooltip(Tooltip.create(Component.literal(scope == Scope.ITEM ? "Saves these on the item. Anyone with this mod can use it."
                : "Saves these on your computer. Nobody else can see or use them.")));
        buildScope(PAD + 50, Math.min(200, width - PAD - 142 - (PAD + 50)));
        addRenderableWidget(PanelButton.of(width - PAD - 138, barY, 42, 18, Component.literal("Copy"), () -> {
            if (!commitRaw()) return;
            minecraft.keyboardHandler.setClipboard(asTag().toString());
            show("Copied all binds", true);
        }));
        addRenderableWidget(PanelButton.of(width - PAD - 92, barY, 42, 18, Component.literal("Paste"), () -> {
            CompoundTag pasted = parse(minecraft.keyboardHandler.getClipboard());
            if (pasted == null) return;
            List<Bind> read = ItemBinds.read(pasted);
            if (read.isEmpty()) {
                show("There are no binds on your clipboard", false);
                return;
            }
            load(read);
            rawText = pretty(asTag());
            changed = true;
            rebuildWidgets();
        }));

        if (raw) buildRaw();
        else buildBinds();
        if (focusAction && !actionBoxes.isEmpty()) {
            setInitialFocus(actionBoxes.getFirst());
            setFocused(actionBoxes.getFirst());
        }
        focusAction = false;
    }

    /** The button that picks which items the binds are for. */
    private void buildScope(int x, int w) {
        String type = ItemBinds.typeName(item);
        List<Scope> scopes = new ArrayList<>();
        if (canBeOnItem()) scopes.add(Scope.ITEM);
        if (canBeOnItem() || ItemBinds.bindId(item) != null) scopes.add(Scope.ID);
        if (name != null) scopes.add(Scope.NAME);
        scopes.add(Scope.TYPE);
        PanelButton button = PanelButton.of(x, height - BAR, w, 18, Component.literal("For: " + switch (scope) {
            case ITEM -> "this item (shareable)";
            case ID -> "this item (only you)";
            case NAME -> name;
            case TYPE -> "every " + type;
        }), () -> {
            scope = scopes.get((scopes.indexOf(scope) + 1) % scopes.size());
            changed = true;
            if (scope == Scope.TYPE && ItemBinds.typeHasBinds(item)) show("Saving replaces the binds every " + type + " has now", false);
            rebuildWidgets();
        });
        button.active = scopes.size() > 1;
        addRenderableWidget(button).setTooltip(Tooltip.create(Component.literal(switch (scope) {
            case ITEM -> "The binds are on the item. Give it to someone with this mod and it works for them too.";
            case ID -> "Only for you: works on this item and copies of it. It gets a hidden id; the commands stay on your computer.";
            case NAME -> "Only for you: works on any " + type + " named \"" + name + "\".";
            case TYPE -> "Only for you: works on every " + type + " without binds of its own.";
        } + (canBeOnItem() ? "" : "\nIn creative mode the binds can go on the item, to share it.") + (button.active ? "\nClick to change." : ""))));
    }

    private void buildRaw() {
        int w = width - PAD * 2, h = height - 38 - BAR - 6;
        PanelArea area = textFrame = new PanelArea(PAD, 38, w, h);
        MultiLineEditBox box = addRenderableWidget(area.hold(MultiLineEditBox.builder().setX(PAD).setY(38).setShowBackground(false)
                .build(font, w, h, Component.literal("Binds as text"))));
        box.setCharacterLimit(65536);
        box.setValue(rawText);
        box.setValueListener(text -> {
            rawText = text;
            changed = true;
        });
        setInitialFocus(box);
    }

    private void buildBinds() {
        int top = 25, bottom = height - BAR - 6;
        int listW = listW();
        int buttonW = (listW - 12) / 4;
        if (pane == Pane.TRIGGERS && selected < binds.size()) {
            Bind bind = binds.get(selected);
            PanelScrollList<Trigger> shown = new PanelScrollList<>(PAD, top, listW, bottom - top - 20, 16, (g, t, i, x, y, w, h, hovered) ->
                    g.text(font, BoxLook.fit(font, t.label, w - 10), x + 5, y + 4, t == bind.trigger ? PanelButton.ACCENT_HOVER : BoxLook.TEXT),
                    (t, i, lx) -> {
                        bind.trigger = t;
                        pane = Pane.BINDS;
                        changed = true;
                        rebuildWidgets();
                    });
            shown.picked((t, i) -> t == bind.trigger);
            shown.setEntries(List.of(Trigger.values()));
            addRenderableWidget(shown);
        } else if (pane == Pane.IDEAS) {
            PanelScrollList<Template> shown = new PanelScrollList<>(PAD, top, listW, bottom - top - 20, 24, (g, t, i, x, y, w, h, hovered) -> {
                g.text(font, BoxLook.fit(font, t.name(), w - 10), x + 5, y + 3, PanelButton.ACCENT);
                g.text(font, BoxLook.fit(font, summary(t.bind()), w - 10), x + 5, y + 13, BoxLook.TEXT_DIM);
            }, (t, i, lx) -> addBind(t.bind().copy()));
            shown.setEntries(TEMPLATES);
            addRenderableWidget(shown);
        } else {
            PanelScrollList<Bind> shown = new PanelScrollList<>(PAD, top, listW, bottom - top - 20, 24, (g, b, i, x, y, w, h, hovered) -> {
                g.text(font, BoxLook.fit(font, b.trigger.label, w - 10), x + 5, y + 3, i == selected ? PanelButton.ACCENT_HOVER : BoxLook.TEXT);
                g.text(font, BoxLook.fit(font, summary(b), w - 10), x + 5, y + 13, BoxLook.TEXT_DIM);
            }, (b, i, lx) -> {
                selected = i;
                actionOffset = 0;
                rebuildWidgets();
            });
            shown.picked((b, i) -> i == selected);
            shown.setEntries(binds);
            addRenderableWidget(shown);
        }
        int by = bottom - 16;
        tip(PanelButton.of(PAD, by, buttonW, 16, Component.literal("+"), () -> addBind(Bind.of(Trigger.HIT_PLAYER, ""))), "New bind");
        tip(PanelButton.of(PAD + buttonW + 4, by, buttonW, 16, Component.literal("Copy"), () -> {
            if (selected < binds.size()) addBind(binds.get(selected).copy());
        }), "Duplicate the selected bind");
        tip(PanelButton.of(PAD + 2 * (buttonW + 4), by, buttonW, 16, Component.literal("Del"), () -> {
            if (selected >= binds.size()) return;
            binds.remove(selected);
            selected = Math.max(0, selected - 1);
            changed = true;
            rebuildWidgets();
        }).danger(true), "Remove the selected bind");
        tip(PanelButton.of(PAD + 3 * (buttonW + 4), by, listW - 3 * (buttonW + 4), 16, Component.literal("Ideas"), () -> {
            pane = pane == Pane.IDEAS ? Pane.BINDS : Pane.IDEAS;
            rebuildWidgets();
        }).selected(pane == Pane.IDEAS),"Ready-made binds to start from");

        int editorX = PAD + listW + 8;
        if (selected < binds.size()) buildEditor(binds.get(selected), editorX, top, width - PAD - editorX, bottom);
    }

    private int listW() {
        return Math.clamp(width / 3, 110, 190);
    }

    private void tip(PanelButton button, String text) {
        addRenderableWidget(button).setTooltip(Tooltip.create(Component.literal(text)));
    }

    private void addBind(Bind bind) {
        binds.add(bind);
        selected = binds.size() - 1;
        lastAction = 0;
        actionOffset = 0;
        changed = true;
        focusAction = true;
        pane = Pane.BINDS;
        rebuildWidgets();
    }

    private void buildEditor(Bind bind, int x, int y, int w, int bottom) {
        tip(PanelButton.of(x, y, w, 16, Component.literal("When: " + bind.trigger.label), () -> {
            pane = pane == Pane.TRIGGERS ? Pane.BINDS : Pane.TRIGGERS;
            rebuildWidgets();
        }).selected(pane == Pane.TRIGGERS), "Pick what sets this off, from the list on the left");
        y += 18;

        // Two rows when four wouldn't fit their labels.
        int perLine = w >= 372 ? 4 : 2;
        int ow = (w - (perLine - 1) * 2) / perLine;
        int x3 = perLine == 4 ? x + 2 * (ow + 2) : x, x4 = x3 + ow + 2;
        int y2 = perLine == 4 ? y : y + 18;
        option(x, y, ow, bind.fill ? "Prefill chat" : "Run", "Run: does all actions at once.\nPrefill chat: only types the first command or \"chat:\" text into chat, for you to finish and send."
                + (bind.trigger.player ? " Holding Shift does the opposite, unless Shift is set." : ""), () -> bind.fill = !bind.fill);
        option(x + ow + 2, y, ow, switch (bind.sneak) {
            case "yes" -> "Shift: held";
            case "no" -> "Shift: not held";
            default -> "Shift: any";
        }, "Whether you need to hold Shift. Two binds can share a trigger this way.",
                () -> bind.sneak = SNEAK.get((SNEAK.indexOf(bind.sneak) + 1) % SNEAK.size()));
        if (bind.trigger.stoppable) {
            option(x3, y2, ow, bind.normal ? "Click: kept" : "Click: replaced", "Replaced: the normal hit or click doesn't happen.\nKept: it does, as well as this.",
                    () -> bind.normal = !bind.normal);
        } else {
            PanelButton kept = PanelButton.of(x3, y2, ow, 16, Component.literal("Click: kept"), () -> {
            });
            kept.active = false;
            tip(kept, "This runs after it has happened, so it can't be stopped.");
        }
        option(x4, y2, ow, "Every " + (bind.cooldownMs == 0 ? "time" : bind.cooldownMs / 1000.0 + "s"),
                "The shortest time between two runs", () -> {
                    int next = 0;
                    while (next < COOLDOWNS.length && COOLDOWNS[next] <= bind.cooldownMs) next++;
                    bind.cooldownMs = COOLDOWNS[next % COOLDOWNS.length];
                });
        y = y2 + 20;

        // Variables sit at the bottom; the actions get the rest.
        int perRow = Math.max(4, w / 52);
        int variableRows = (ItemBinds.VARIABLES.size() + perRow - 1) / perRow;
        int variablesTop = bottom - variableRows * 14;
        labelX = x;
        actionsLabelY = y + 3;
        variablesLabelY = variablesTop - 10;
        int rows = Math.clamp((variablesLabelY - 2 - y - 15) / 18, 1, ItemBinds.MAX_ACTIONS);
        actionOffset = Math.clamp(actionOffset, 0, ItemBinds.MAX_ACTIONS - rows);
        long used = bind.actions.stream().filter(a -> !a.isBlank()).count();
        actionsLabel = "Actions, top to bottom";
        if (rows < ItemBinds.MAX_ACTIONS) {
            if (rows < used) actionsLabel = "Actions " + (actionOffset + 1) + "-" + (actionOffset + rows) + ", " + used + " used";
            tip(PanelButton.of(x + w - 34, y, 16, 13, Component.literal("▲"), () -> scrollActions(-rows)), "Earlier actions");
            tip(PanelButton.of(x + w - 16, y, 16, 13, Component.literal("▼"), () -> scrollActions(rows)), "More actions");
        }
        y += 15;
        lastAction = Math.min(lastAction, rows - 1);
        for (int i = 0; i < rows; i++) {
            int index = actionOffset + i;
            EditBox box = addRenderableWidget(new PanelField(font, x, y + i * 18, w, 16, Component.literal("Action " + (index + 1))));
            box.setMaxLength(32767);
            if (index == 0) box.setHint(Component.literal("/command, chat: text, wait 1s or @copy text").withStyle(ChatFormatting.DARK_GRAY));
            box.setValue(index < bind.actions.size() ? bind.actions.get(index) : "");
            box.moveCursorToStart(false);
            box.setResponder(text -> {
                while (bind.actions.size() <= index) bind.actions.add("");
                bind.actions.set(index, text);
                changed = true;
                color(box, bind.trigger);
            });
            color(box, bind.trigger);
            actionBoxes.add(box);
        }

        int vw = (w - (perRow - 1) * 2) / perRow;
        for (int i = 0; i < ItemBinds.VARIABLES.size(); i++) {
            Variable v = ItemBinds.VARIABLES.get(i);
            boolean works = v.worksWith(bind.trigger);
            PanelButton button = PanelButton.of(x + (i % perRow) * (vw + 2), variablesTop + (i / perRow) * 14, vw, 13, Component.literal(v.name()), () -> insert(v));
            button.active = works;
            addRenderableWidget(button).setTooltip(Tooltip.create(Component.literal("{" + v.name() + "}: " + v.help()
                    + (works ? "" : "\nNot available for \"" + bind.trigger.label + "\""))));
        }
    }

    private void scrollActions(int by) {
        actionOffset += by;
        lastAction = 0;
        rebuildWidgets();
    }

    private void option(int x, int y, int w, String label, String help, Runnable change) {
        addRenderableWidget(PanelButton.of(x, y, w, 16, Component.literal(label), () -> {
            change.run();
            changed = true;
            rebuildWidgets();
        })).setTooltip(Tooltip.create(Component.literal(help)));
    }

    private void insert(Variable variable) {
        if (lastAction >= actionBoxes.size()) return;
        EditBox box = actionBoxes.get(lastAction);
        box.insertText("{" + variable.name() + "}");
        setFocused(box);
    }

    @Override
    public void setFocused(@Nullable GuiEventListener focused) {
        super.setFocused(focused);
        int index = actionBoxes.indexOf(focused);
        if (index >= 0) lastAction = index;
    }

    /** Red when a variable can't work with the trigger, yellow for text that isn't a known kind of action. */
    private static void color(EditBox box, Trigger trigger) {
        String text = box.getValue().trim();
        box.setTextColor(problem(text, trigger) != null ? 0xFFFF5555
                : text.isEmpty() || text.matches("(?i)(/|@|chat:|wait\\s+\\d).*") ? 0xFFE0E0E0 : 0xFFFFD073);
    }

    private static @Nullable String problem(String action, Trigger trigger) {
        Matcher m = VARIABLE.matcher(action);
        while (m.find()) {
            for (Variable v : ItemBinds.VARIABLES) {
                if (v.name().equals(m.group(1)) && !v.worksWith(trigger)) return "{" + v.name() + "} doesn't work with \"" + trigger.label + "\"";
            }
        }
        return null;
    }

    private static String summary(Bind bind) {
        String first = bind.actions.stream().filter(a -> !a.isBlank()).findFirst().orElse("(nothing yet)");
        long count = bind.actions.stream().filter(a -> !a.isBlank()).count();
        return (bind.sneak.equals("yes") ? "Shift: " : "") + first + (count > 1 ? " +" + (count - 1) : "");
    }

    // ---------------------------------------------------------------- text and saving

    private static String pretty(CompoundTag tag) {
        return tag.isEmpty() ? "{}" : new SnbtPrinterTagVisitor().visit(tag);
    }

    private @Nullable CompoundTag parse(@Nullable String text) {
        if (text == null || text.isBlank()) return new CompoundTag();
        try {
            Tag tag = TagParser.create(NbtOps.INSTANCE).parseFully(text.trim());
            if (tag instanceof CompoundTag compound) return compound;
            show("The text must start with { and end with }", false);
        } catch (CommandSyntaxException | RuntimeException e) {
            show("Can't read that: " + e.getMessage(), false);
        }
        return null;
    }

    /** Takes over what was typed in the text view. False if it isn't valid. */
    private boolean commitRaw() {
        if (!raw) return true;
        CompoundTag tag = parse(rawText);
        if (tag == null) return false;
        List<Bind> read = ItemBinds.read(tag);
        if (read.isEmpty() && !tag.isEmpty()) {
            show("There are no valid binds in this text. Leave only {} to remove them all.", false);
            return false;
        }
        load(read);
        return true;
    }

    private void setRaw(boolean value) {
        if (raw == value || !commitRaw()) return;
        raw = value;
        if (raw) rawText = pretty(asTag());
        rebuildWidgets();
    }

    private void save() {
        if (!commitRaw() || minecraft.player == null) return;
        for (Bind bind : binds) {
            for (String action : bind.actions) {
                String problem = problem(action, bind.trigger);
                if (problem != null) {
                    show(problem, false);
                    return;
                }
            }
        }
        ItemBinds.Saved saved = ItemBinds.save(minecraft.player, item, scope, kept(), editor);
        show(saved.message(), saved.ok());
        if (!saved.ok()) return;
        item = saved.item().copy();
        blocked = false;
        changed = false;
        rebuildWidgets();
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void extractScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // The window: title bar with the item, and a line above the bottom buttons.
        g.fill(0, 0, width, height, 0xA0000000);
        BoxLook.panel(g, EDGE, EDGE, width - EDGE * 2, height - EDGE * 2, 0);
        BoxLook.header(g, font, EDGE, EDGE, width - EDGE * 2, HEAD, item, "", PanelButton.ACCENT);
        BoxLook.divider(g, PAD, height - BAR - 4, width - PAD * 2);
        int titleX = EDGE + 22, titleW = headerLeft - titleX - 4;
        if (item.isEmpty()) {
            g.text(font, title, titleX, EDGE + 5, BoxLook.TEXT);
            extractWidgets(g, mouseX, mouseY, partialTick);
            g.centeredText(font, Component.literal("Hold the item you want to bind, then open this again."), width / 2, height / 2 - 4, BoxLook.TEXT);
            return;
        }
        if (System.currentTimeMillis() < statusUntil) {
            // The last message takes the place of the title for a moment.
            BoxLook.light(g, titleX + 1, EDGE + 6, statusColor);
            g.text(font, BoxLook.fit(font, status.getString(), titleW - 11), titleX + 11, EDGE + 5, statusColor);
        } else if (blocked) {
            g.text(font, BoxLook.fit(font, "Someone else bound this. Save to use it", titleW), titleX, EDGE + 5, PanelButton.DANGER);
        } else {
            String mark = changed ? "  unsaved" : "";
            String heading = BoxLook.fit(font, title.getString() + ": " + item.getHoverName().getString(), titleW - font.width(mark));
            g.text(font, heading, titleX, EDGE + 5, BoxLook.TEXT);
            g.text(font, mark, titleX + font.width(heading), EDGE + 5, PanelButton.ACCENT);
        }
        if (!raw) BoxLook.dividerDown(g, PAD + listW() + 3, EDGE + HEAD, height - BAR - 4 - EDGE - HEAD);
        if (textFrame != null) textFrame.extract(g, mouseX, mouseY);
        extractWidgets(g, mouseX, mouseY, partialTick);

        if (raw) {
            g.text(font, "All binds as text, to edit or share", PAD, 27, BoxLook.TEXT_DIM);
        } else if (selected < binds.size()) {
            g.text(font, actionsLabel, labelX, actionsLabelY, BoxLook.TEXT_DIM);
            g.text(font, "Click to insert", labelX, variablesLabelY, BoxLook.TEXT_DIM);
        } else {
            int room = width - PAD * 2 - listW() - 8;
            String help = "Press + for a new bind, or Ideas for ready-made ones.";
            g.text(font, font.width(help) <= room ? help : "Press + or Ideas to start.", PAD + listW() + 8, 32, BoxLook.TEXT_DIM);
        }
    }
}
