package tfmadminpanel.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignText;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.RemoteSign;
import tfmadminpanel.SignBookSpyStore.Entry;
import tfmadminpanel.SignBookSpyStore.ServerAction;
import tfmadminpanel.SignBookViews;
import tfmadminpanel.SignBookViews.SignView;
import tfmadminpanel.Translator;
import tfmadminpanel.compat.CompatDraw;
import tfmadminpanel.compat.CompatScreen;
import tfmadminpanel.toolkit.SafetySigns;

import java.util.ArrayList;
import java.util.List;

/** A spied sign as it was written, which can also be changed where it stands. */
public class SignScreen extends CompatScreen {
    static final int W = 312, H = 172;
    private static final int HEADER_H = 19, COLUMN = 146;
    private static final int ACCENT = 0xFFE2A33C, GREEN = 0xFF2A6B50;

    private final @Nullable Screen parent;
    private final Entry entry;
    private @Nullable ServerAction shown;
    private SignView view;
    private final ItemStack icon = new ItemStack(Items.OAK_SIGN);

    /** The sign as it is on the server while it's edited, or null while it's only looked at. */
    private @Nullable CompoundTag tag;
    /** What's in the fields: front and back. */
    private final List<List<String>> typed = List.of(new ArrayList<>(), new ArrayList<>());
    /** The warning that was filled in, if any, and which one comes next. */
    private @Nullable SignText warning;
    private int nextWarning;
    private RemoteSign.@Nullable Place elsewhere;
    private boolean busy;
    private String status = "";
    private boolean statusOk = true;

    public SignScreen(@Nullable Screen parent, Entry entry, @Nullable ServerAction action) {
        super(Component.literal(entry.player + "'s sign"));
        this.parent = parent;
        this.entry = entry;
        show(action);
        if (!SignBookViews.complete(entry)) status = "Only the lines from the message. The server no longer has the rest";
    }

    private void show(@Nullable ServerAction action) {
        shown = action;
        view = (SignView) (action != null && SignBookViews.get(action) instanceof SignView saved ? saved : SignBookViews.latest(entry));
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        RemoteSign.cancel(this);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- what RemoteSign reports

    /** Looks for the sign and opens its fields once its text is here. */
    public void edit() {
        busy = true;
        elsewhere = null;
        RemoteSign.load(this, entry);
        rebuildWidgets();
    }

    public void status(String text, boolean ok) {
        status = text;
        statusOk = ok;
        if (!ok && busy) {
            busy = false;
            rebuildWidgets();
        }
    }

    public void loaded(CompoundTag sign, SignText front, SignText back) {
        tag = sign;
        warning = null;
        fill(typed.getFirst(), front);
        fill(typed.getLast(), back);
        busy = false;
        status("", true);
        rebuildWidgets();
    }

    public void saved() {
        // What's there now, with the old look, until the screen is closed.
        view = new SignView(view.block(), written(typed.getFirst(), warning == null ? SignText.EMPTY : warning), written(typed.getLast(), SignText.EMPTY));
        shown = null;
        tag = null;
        busy = false;
        status("Saved on the sign", true);
        rebuildWidgets();
    }

    /** It's in another world, or too far from anyone for the server to have it loaded. */
    public void elsewhere(RemoteSign.Place place) {
        elsewhere = place;
        busy = false;
        status("It's far away in " + place.world() + ", at " + place.pos().getX() + " " + place.pos().getY() + " " + place.pos().getZ(), true);
        rebuildWidgets();
    }

    private static void fill(List<String> lines, SignText text) {
        lines.clear();
        text.getMessages(false).forEach(line -> lines.add(line.getString()));
    }

    /** The lines, with the look of the ones that are still as they were. */
    private static SignText written(List<String> lines, SignText look) {
        SignText.Mutable text = look.asMutable();
        for (int i = 0; i < SignText.LINES; i++) {
            if (!look.getMessages(false).get(i).getString().equals(lines.get(i))) text.setLine(i, Component.literal(lines.get(i)));
        }
        return text.asImmutable();
    }

    // ---------------------------------------------------------------- widgets

    private int left() {
        return (width - W) / 2;
    }

    private int top() {
        return Math.max(4, (height - H) / 2);
    }

    private int signsTop() {
        return top() + HEADER_H + 32;
    }

    private boolean hanging() {
        return view.block() instanceof CeilingHangingSignBlock || view.block() instanceof WallHangingSignBlock;
    }

    /** The back of a sign on a wall can't be seen. */
    private boolean oneSide() {
        return view.block() instanceof WallSignBlock || tag == null && !view.back().hasMessage(false);
    }

    private int columnX(int side) {
        return oneSide() ? left() + (W - COLUMN) / 2 : left() + 6 + side * (W - 12 - COLUMN);
    }

    @Override
    protected void init() {
        int x = left() + 6, y = top() + H - 22, w = W - 12;
        if (tag != null) {
            for (int side = 0; side < (oneSide() ? 1 : 2); side++) {
                List<String> lines = typed.get(side);
                for (int i = 0; i < SignText.LINES; i++) {
                    int line = i;
                    EditBox box = addRenderableWidget(new PanelField(font, columnX(side), signsTop() + i * 18, COLUMN, 16, Component.literal("Line " + (i + 1))));
                    box.setMaxLength(384);
                    box.setValue(lines.get(i));
                    box.moveCursorToStart(false);
                    box.setResponder(text -> {
                        lines.set(line, text);
                        color(box);
                    });
                    color(box);
                    if (side == 0 && i == 0) setInitialFocus(box);
                }
            }
            int part = (w - 12) / 4;
            PanelButton save = button(x, y, part, "Save", () -> {
                busy = true;
                rebuildWidgets();
                RemoteSign.save(this, entry, tag, typed.getFirst(), typed.getLast(), warning == null ? null : written(typed.getFirst(), warning));
            });
            save.active = !busy;
            save.selected(true);
            button(x + part + 4, y, part, "Warning", () -> {
                List<SignText> warnings = SafetySigns.datingWarnings(hanging());
                warning = warnings.get(nextWarning++ % warnings.size());
                fill(typed.getFirst(), warning);
                typed.getLast().replaceAll(line -> "");
                status("Click again for another one. The sign will be waxed", true);
                rebuildWidgets();
            }).setTooltip(Tooltip.create(Component.literal("Puts a \"no e-dating\" warning on the sign, waxed so it can't be changed back by hand")));
            button(x + 2 * (part + 4), y, part, "Clear text", () -> {
                warning = null;
                typed.forEach(lines -> lines.replaceAll(line -> ""));
                status("", true);
                rebuildWidgets();
            }).danger(true);
            button(x + 3 * (part + 4), y, w - 3 * (part + 4), "Cancel", () -> {
                tag = null;
                busy = false;
                status("", true);
                rebuildWidgets();
            });
            return;
        }

        // Before and After, if the server showed both.
        List<ServerAction> views = entry.actions.stream().filter(action -> action.label().equals("Before") || action.label().equals("After")).toList();
        if (views.size() == 2 && !busy) {
            int tab = 60;
            for (int i = 0; i < 2; i++) {
                ServerAction action = views.get(i);
                if (SignBookViews.get(action) == null) continue;
                button(left() + W / 2 - tab - 1 + i * (tab + 2), top() + HEADER_H + 3, tab, action.label(), () -> {
                    show(action);
                    rebuildWidgets();
                }).selected(action == shown);
            }
        }
        int quarter = (w - 12) / 4;
        PanelButton edit;
        if (elsewhere != null) {
            edit = button(x, y, quarter, "Go and edit", () -> RemoteSign.travel(entry));
        } else {
            edit = button(x, y, quarter, busy ? "Wait" : "Edit sign", this::edit);
            edit.setTooltip(Tooltip.create(Component.literal("Changes the real sign, however far away it is. You need to be op.")));
        }
        edit.active = !busy;
        edit.selected(true);
        button(x + quarter + 4, y, quarter, "Translate", () -> Translator.toggle(entry)).setTooltip(Tooltip.create(
                Component.literal("Translate the sign into your game's language, or hide the translation. Sends the text to mymemory.translated.net, without the player's name.")));
        button(x + 2 * (quarter + 4), y, quarter, "TPO", () -> {
            if (minecraft.getConnection() != null) minecraft.getConnection().sendCommand("tpo " + entry.player);
        }).setTooltip(Tooltip.create(Component.literal("Go to " + entry.player)));
        button(x + 3 * (quarter + 4), y, w - 3 * (quarter + 4), "Copy", () -> {
            List<String> lines = new ArrayList<>();
            for (SignText text : List.of(view.front(), view.back())) {
                text.getMessages(false).stream().map(Component::getString).filter(line -> !line.isBlank()).forEach(lines::add);
            }
            minecraft.keyboardHandler.setClipboard(String.join("\n", lines));
            status("Copied the text", true);
        });
    }

    private PanelButton button(int x, int y, int w, String label, Runnable action) {
        return addRenderableWidget(PanelButton.of(x, y, w, 16, Component.literal(label), action));
    }

    /** Red when the end of the line won't fit on the sign. */
    private void color(EditBox box) {
        box.setTextColor(font.width(box.getValue()) > (hanging() ? 60 : 90) ? 0xFFFF7A85 : BoxLook.TEXT);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void extractScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int x = left(), y = top();
        g.fill(0, 0, width, height, 0x90000000);
        BoxLook.panel(g, x, y, W, H, 0);
        BoxLook.header(g, font, x, y, W, HEADER_H, icon, title.getString(), ACCENT);
        g.text(font, entry.time, x + W - font.width(entry.time) - 6, y + 6, BoxLook.TEXT_DIM, false);
        for (int side = 0; side < (oneSide() ? 1 : 2); side++) {
            int middle = columnX(side) + COLUMN / 2;
            if (!oneSide()) {
                String label = side == 0 ? "Front" : "Back";
                g.text(font, label, middle - font.width(label) / 2, signsTop() - 11, BoxLook.TEXT_DIM, false);
            }
            if (tag == null) sign(g, side == 0 ? view.front() : view.back(), middle);
        }
        String line = status;
        if (tag != null && line.isEmpty() && typed.stream().flatMap(List::stream).anyMatch(text -> font.width(text) > (hanging() ? 60 : 90))) {
            line = "The end of a red line won't be seen";
        }
        line = font.plainSubstrByWidth(line, W - 12);
        if (tag == null && entry.translation != null && !busy) {
            List<String> lines = SignBookOverlay.wrapText(font, entry.translation.text(), W - 12, W - 12, 2);
            for (int i = 0; i < lines.size(); i++) {
                String part = lines.get(i);
                g.text(font, part, x + (W - font.width(part)) / 2, y + H - 34 - (lines.size() - 1 - i) * 10, SignBookOverlay.translationColor(entry), false);
            }
        } else {
            g.text(font, line, x + (W - font.width(line)) / 2, y + H - 34, statusOk ? BoxLook.TEXT_DIM : 0xFFFF7A85, false);
        }
        extractWidgets(g, mouseX, mouseY, partialTick);
    }

    /** The board and its text as in the game's own sign screen. */
    private void sign(GuiGraphicsExtractor g, SignText text, int middle) {
        boolean hanging = hanging();
        int boardH = hanging ? 72 : 47, lineH = hanging ? 9 : 10;
        int top = signsTop() + (72 - boardH) / 2;
        String wood = view.block() instanceof SignBlock block ? block.type().name() : "oak";
        Identifier texture = Identifier.withDefaultNamespace("textures/gui/" + (hanging ? "hanging_signs/" : "signs/") + wood + ".png");
        g.pose().pushMatrix();
        g.pose().translate(middle, top);
        float scale = hanging ? 4.5F : 3.9F;
        g.pose().scale(scale, scale);
        if (hanging) CompatDraw.texture(g, texture, -8, 0, 16, 16, 16, 16);
        else CompatDraw.texture(g, texture, -12, 0, 24, 12, 24, 26);
        g.pose().popMatrix();

        int dye = CompatDraw.signColor(text.getColor());
        int color = ARGB.opaque(text.hasGlowingText() ? text.getColor() == DyeColor.BLACK ? 0xFFF0EBCC : dye : ARGB.scaleRGB(dye, 0.4F));
        // A hanging sign's board is its lower part.
        int first = hanging ? top + 31 : top + (boardH - 4 * lineH) / 2 + 1;
        List<Component> lines = text.getMessages(false);
        for (int i = 0; i < lines.size(); i++) {
            var fitting = font.split(lines.get(i), hanging ? 60 : 90);
            if (!fitting.isEmpty()) g.text(font, fitting.getFirst(), middle - font.width(fitting.getFirst()) / 2, first + i * lineH, color, false);
        }
    }
}
