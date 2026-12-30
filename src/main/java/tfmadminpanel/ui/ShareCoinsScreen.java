package tfmadminpanel.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tfmadminpanel.CoinShare;
import tfmadminpanel.compat.CompatScreen;

import java.util.Locale;

/** Asks how many of your own coins to split between everyone online, and shows what each of them gets. */
public class ShareCoinsScreen extends CompatScreen {
    private static final int W = 240, H = 122, HEADER_H = 19;
    private static final int GREEN = 0xFF72D879;

    private final long wallet;
    private final String nothingTo;
    private final ItemStack icon = new ItemStack(Items.SUNFLOWER);
    private String typed = "";
    private PanelButton share;

    /**
     * @param wallet    what the server says you have
     * @param suggested the amount to start with, or 0 for none
     * @param nothingTo who gets none, or empty
     */
    public ShareCoinsScreen(long wallet, long suggested, String nothingTo) {
        super(Component.literal("Share my coins"));
        this.wallet = wallet;
        this.nothingTo = nothingTo;
        if (suggested > 0) typed = String.valueOf(suggested);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int left() {
        return (width - W) / 2;
    }

    private int top() {
        return Math.max(4, (height - H) / 2);
    }

    /** The coins to split, or -1 while there's no usable number. */
    private long amount() {
        long amount = CoinShare.amount(typed);
        return amount > wallet ? -1 : amount;
    }

    private long each() {
        return amount() <= 0 ? 0 : CoinShare.share(amount(), CoinShare.others());
    }

    @Override
    protected void init() {
        int x = left() + 8, y = top() + HEADER_H + 19, w = W - 16;
        PanelField field = addRenderableWidget(new PanelField(font, x, y, w, 18, Component.literal("Amount")));
        field.setHint(Component.literal("How many coins in total?").withStyle(ChatFormatting.DARK_GRAY));
        field.setMaxLength(20);
        field.setValue(typed);
        field.setResponder(text -> {
            typed = text;
            share.active = each() > 0;
        });
        setInitialFocus(field);

        int quarter = (w - 12) / 4;
        String[] labels = {"10%", "25%", "50%", "All"};
        int[] percents = {10, 25, 50, 100};
        for (int i = 0; i < 4; i++) {
            long part = wallet / 100 * percents[i] + wallet % 100 * percents[i] / 100;
            int bx = x + i * (quarter + 4);
            addRenderableWidget(PanelButton.of(bx, y + 22, i == 3 ? x + w - bx : quarter, 14, Component.literal(labels[i]), () -> field.setValue(String.valueOf(part))));
        }

        int half = (w - 4) / 2;
        share = addRenderableWidget(PanelButton.of(x, top() + H - 24, half, 18, Component.literal("Share"), this::send).selected(true));
        share.active = each() > 0;
        addRenderableWidget(PanelButton.of(x + half + 4, top() + H - 24, w - half - 4, 18, Component.literal("Cancel"), this::onClose));
    }

    private void send() {
        long amount = amount(), each = each();
        if (each <= 0) return;
        onClose();
        CoinShare.payOwn(amount, each, nothingTo);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Enter in the field shares. On a button it presses that button, as always.
        if ((event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) && getFocused() instanceof PanelField) {
            send();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    protected void extractScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int x = left(), y = top();
        g.fill(0, 0, width, height, 0x90000000);
        BoxLook.panel(g, x, y, W, H, 0);
        BoxLook.header(g, font, x, y, W, HEADER_H, icon, title.getString(), PanelButton.ACCENT);
        String have = String.format(Locale.ROOT, "You have %,d coins", wallet) + (nothingTo.isEmpty() ? "" : ". None go to " + nothingTo);
        g.text(font, BoxLook.fit(font, have, W - 16), x + 8, y + HEADER_H + 6, BoxLook.TEXT_DIM, false);

        // Counted again every time, as players come and go while this is open.
        int others = CoinShare.others();
        long amount = CoinShare.amount(typed), each = each();
        share.active = each > 0;
        String line;
        int color = PanelButton.DANGER;
        if (others == 0) line = "Nobody else is online";
        else if (typed.isBlank()) {
            line = others + " other players are online";
            color = BoxLook.TEXT_DIM;
        } else if (amount < 0) line = "Type a number, such as 500 or 5k";
        else if (amount > wallet) line = "You don't have that many";
        else if (each == 0) line = "Too few: " + others + " players need at least " + others;
        else {
            // The part of whoever gets none comes back to you.
            int paid = others - (CoinShare.paidToo(nothingTo) ? 1 : 0);
            line = String.format(Locale.ROOT, "%,d each for %d players, you keep %,d", each, paid, wallet - each * paid);
            color = GREEN;
        }
        g.text(font, BoxLook.fit(font, line, W - 16), x + 8, y + H - 39, color, false);
        extractWidgets(g, mouseX, mouseY, partialTick);
    }
}
