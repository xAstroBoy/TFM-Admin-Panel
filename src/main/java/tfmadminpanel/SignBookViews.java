package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignText;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.SignBookSpyStore.Entry;
import tfmadminpanel.SignBookSpyStore.Kind;
import tfmadminpanel.SignBookSpyStore.ServerAction;
import tfmadminpanel.ui.SignScreen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps every spied sign and book, so they can be opened at any time.
 * The server only answers a [View] click for 10 minutes, and shows a sign as a fake block below the player that is gone
 * after a minute or a few steps. So each one is asked for as soon as it's reported, and the answer is kept instead of shown.
 */
public final class SignBookViews {
    public sealed interface View {
    }

    public record SignView(Block block, SignText front, SignText back) implements View {
    }

    public record BookView(List<Component> pages) implements View {
    }

    private record Job(Entry entry, ClickEvent.Custom click, int tries) {
        boolean book() {
            return entry.kind == Kind.BOOK;
        }
    }

    /** A little less than the server's 10 minutes. */
    private static final long LIFETIME_MS = 580_000L;
    private static final int MAX_VIEWS = 1500, MAX_TRIES = 3;
    /** Ticks to wait for an answer, and between two questions. */
    private static final int ANSWER = 60, PAUSE = 4;
    /** Ticks a held back packet waits for the rest of the answer. They all come at once. */
    private static final int HOLD = 3;

    private static final Map<ClickEvent, View> VIEWS = new LinkedHashMap<>();
    private static final Deque<Job> QUEUE = new ArrayDeque<>();
    private static @Nullable Object server;
    private static @Nullable Job current;
    private static int waited, pause;
    /** What the user clicked before it was here. */
    private static @Nullable ClickEvent wanted;

    /** Packets that look like part of the answer. They go on to the game if they turn out not to be. */
    private static @Nullable ClientboundBlockUpdatePacket heldBlock;
    private static @Nullable ClientboundBlockEntityDataPacket heldData;
    private static @Nullable Packet<ClientGamePacketListener> heldSlot;
    private static ItemStack heldBook = ItemStack.EMPTY;
    private static int heldFor;
    private static boolean replaying;

    private SignBookViews() {
    }

    /** Asks the server for everything this entry can show. */
    static void fetch(Entry entry) {
        for (ServerAction action : entry.actions) {
            if (action.clickEvent() instanceof ClickEvent.Custom custom && !VIEWS.containsKey(custom)) QUEUE.add(new Job(entry, custom, 0));
        }
    }

    public static @Nullable View get(ServerAction action) {
        return VIEWS.get(action.clickEvent());
    }

    /** The sign or book as it was left, from the server or else from the message. */
    public static View latest(Entry entry) {
        View view = entry.actions.isEmpty() ? null : get(entry.actions.getLast());
        return view != null ? view : fromMessage(entry);
    }

    /** If the server's answer is here, rather than only what fits in the message. */
    public static boolean complete(Entry entry) {
        return !entry.actions.isEmpty() && get(entry.actions.getLast()) != null;
    }

    private static View fromMessage(Entry entry) {
        List<String> lines = GroomDetector.addedLines(entry.summary);
        if (entry.kind == Kind.BOOK) return new BookView(List.of(Component.literal(lines.isEmpty() ? entry.summary : String.join("\n", lines))));
        SignText.Mutable text = SignText.EMPTY.asMutable();
        for (int i = 0; i < Math.min(SignText.LINES, lines.size()); i++) text.setLine(i, Component.literal(lines.get(i)));
        return new SignView(Blocks.OAK_SIGN, text.asImmutable(), SignText.EMPTY);
    }

    // ---------------------------------------------------------------- opening

    /** A click on [View] in chat. False leaves it to the game. */
    public static boolean click(ClickEvent event) {
        if (!(event instanceof ClickEvent.Custom)) return false;
        Entry entry = SignBookSpyStore.find(event);
        if (entry == null) return false;
        for (ServerAction action : entry.actions) {
            if (action.clickEvent().equals(event)) {
                open(entry, action);
                return true;
            }
        }
        return false;
    }

    public static void open(Entry entry, @Nullable ServerAction action) {
        Minecraft mc = Minecraft.getInstance();
        if (action != null && get(action) == null && action.clickEvent() instanceof ClickEvent.Custom custom
                && mc.getConnection() == server && System.currentTimeMillis() - entry.updatedMs < LIFETIME_MS) {
            wanted = custom;
            if (current == null || !current.click().equals(custom)) {
                QUEUE.removeIf(job -> job.click().equals(custom));
                QUEUE.addFirst(new Job(entry, custom, 0));
            }
            if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("Getting it from the server").withStyle(ChatFormatting.GRAY));
            return;
        }
        show(entry, action);
    }

    private static void show(Entry entry, @Nullable ServerAction action) {
        Minecraft mc = Minecraft.getInstance();
        View view = action == null ? null : get(action);
        if (view == null) view = fromMessage(entry);
        Screen parent = mc.gui.screen();
        if (view instanceof BookView book) {
            mc.gui.setScreen(new BookViewScreen(new BookViewScreen.BookAccess(book.pages())) {
                @Override
                public void onClose() {
                    minecraft.gui.setScreen(parent);
                }
            });
        } else {
            mc.gui.setScreen(new SignScreen(parent, entry, action));
        }
    }

    // ---------------------------------------------------------------- asking

    static void tick(Minecraft mc) {
        ClientPacketListener connection = mc.getConnection();
        if (connection != server) {
            server = connection;
            QUEUE.clear();
            current = null;
            wanted = null;
            dropHeld();
        }
        LocalPlayer player = mc.player;
        if (connection == null || player == null) return;
        if (holding() && ++heldFor > HOLD) release();
        if (pause > 0) pause--;
        if (current != null) {
            if (++waited < ANSWER) return;
            Job failed = current;
            current = null;
            release();
            if (failed.tries() + 1 < MAX_TRIES) {
                QUEUE.add(new Job(failed.entry(), failed.click(), failed.tries() + 1));
            } else if (failed.click().equals(wanted)) {
                wanted = null;
                show(failed.entry(), actionOf(failed));
            }
            return;
        }
        if (pause > 0 || QUEUE.isEmpty() || !player.isAlive()) return;
        // For a book the server closes what's open, so those wait until nothing is.
        boolean busy = player.containerMenu != player.inventoryMenu || mc.gui.screen() instanceof AbstractContainerScreen<?>;
        for (Iterator<Job> jobs = QUEUE.iterator(); jobs.hasNext(); ) {
            Job job = jobs.next();
            if (System.currentTimeMillis() - job.entry().updatedMs > LIFETIME_MS) {
                jobs.remove();
                continue;
            }
            if (busy && job.book()) continue;
            jobs.remove();
            current = job;
            waited = 0;
            pause = PAUSE;
            connection.send(new ServerboundCustomClickActionPacket(job.click().id(), job.click().payload()));
            return;
        }
    }

    private static @Nullable ServerAction actionOf(Job job) {
        for (ServerAction action : job.entry().actions) if (action.clickEvent().equals(job.click())) return action;
        return null;
    }

    private static void finish(View view) {
        Job job = current;
        current = null;
        dropHeld();
        if (job == null) return;
        VIEWS.put(job.click(), view);
        if (VIEWS.size() > MAX_VIEWS) {
            Iterator<ClickEvent> oldest = VIEWS.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        if (view instanceof BookView book && complete(job.entry()) && job.click().equals(job.entry().actions.getLast().clickEvent())) {
            SignBookSpyStore.checkPages(job.entry(), book.pages().stream().map(Component::getString).toList());
        }
        // While the writer is likely still next to it.
        if (view instanceof SignView && job.entry().where == null && job.click().equals(job.entry().actions.isEmpty() ? null : job.entry().actions.getLast().clickEvent())) {
            job.entry().where = RemoteSign.findLoaded(job.entry());
        }
        if (job.click().equals(wanted)) {
            wanted = null;
            show(job.entry(), actionOf(job));
        }
    }

    // ---------------------------------------------------------------- the answer; true keeps a packet from the game

    private static boolean waitingFor(boolean book) {
        return !replaying && current != null && current.book() == book;
    }

    public static boolean onBlockUpdate(ClientboundBlockUpdatePacket packet) {
        if (!waitingFor(false)) return false;
        release();
        LocalPlayer player = Minecraft.getInstance().player;
        // The server puts the fake sign 4 blocks below the player, or where it last knew them to be.
        if (player == null || !(packet.getBlockState().getBlock() instanceof SignBlock) || !packet.getPos().closerThan(player.blockPosition(), 24)) return false;
        heldBlock = packet;
        heldFor = 0;
        return true;
    }

    public static boolean onBlockData(ClientboundBlockEntityDataPacket packet) {
        if (!waitingFor(false) || heldBlock == null || !heldBlock.getPos().equals(packet.getPos())) return false;
        heldData = packet;
        return true;
    }

    public static boolean onOpenSign(ClientboundOpenSignEditorPacket packet) {
        if (!waitingFor(false) || heldBlock == null || heldData == null || !heldBlock.getPos().equals(packet.pos())) return false;
        CompoundTag tag = heldData.getTag();
        finish(new SignView(heldBlock.getBlockState().getBlock(), text(tag, "front_text"), text(tag, "back_text")));
        return true;
    }

    static SignText text(CompoundTag sign, String side) {
        Minecraft mc = Minecraft.getInstance();
        Tag tag = sign.get(side);
        if (tag == null || mc.getConnection() == null) return SignText.EMPTY;
        return SignText.CODEC.parse(mc.getConnection().registryAccess().createSerializationContext(NbtOps.INSTANCE), tag).result().orElse(SignText.EMPTY);
    }

    public static boolean onSlot(ClientboundContainerSetSlotPacket packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        // The first of the nine hotbar slots is number 36 there.
        return player != null && packet.getContainerId() == 0 && packet.getSlot() == 36 + player.getInventory().getSelectedSlot()
                && holdBook(packet, packet.getItem());
    }

    public static boolean onInventory(ClientboundSetPlayerInventoryPacket packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && packet.slot() == player.getInventory().getSelectedSlot() && holdBook(packet, packet.contents());
    }

    /** The server puts the book in the player's hand for a moment. */
    private static boolean holdBook(Packet<ClientGamePacketListener> packet, ItemStack stack) {
        if (!waitingFor(true) || !isWanted(stack)) return false;
        release();
        heldSlot = packet;
        heldBook = stack;
        heldFor = 0;
        return true;
    }

    /** Books from elsewhere, such as the one of /ph, have another author. */
    private static boolean isWanted(ItemStack stack) {
        WrittenBookContent content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        return content != null && current != null && content.author().equalsIgnoreCase(current.entry().player);
    }

    /** The server closes the inventory before it shows a book, which would close chat too. */
    public static boolean onClose(int container) {
        LocalPlayer player = Minecraft.getInstance().player;
        return waitingFor(true) && container == 0 && player != null && player.containerMenu == player.inventoryMenu;
    }

    public static boolean onOpenBook(ItemStack held) {
        if (!waitingFor(true)) return false;
        ItemStack book = heldBook.isEmpty() ? held : heldBook;
        if (!isWanted(book)) return false;
        finish(new BookView(List.copyOf(new ArrayList<>(book.get(DataComponents.WRITTEN_BOOK_CONTENT).getPages(false)))));
        return true;
    }

    private static boolean holding() {
        return heldBlock != null || heldSlot != null;
    }

    private static void dropHeld() {
        heldBlock = null;
        heldData = null;
        heldSlot = null;
        heldBook = ItemStack.EMPTY;
    }

    /** Gives the game what turned out to be something else. */
    private static void release() {
        if (!holding()) return;
        ClientboundBlockUpdatePacket block = heldBlock;
        ClientboundBlockEntityDataPacket data = heldData;
        Packet<ClientGamePacketListener> slot = heldSlot;
        dropHeld();
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        replaying = true;
        try {
            if (block != null) block.handle(connection);
            if (data != null) data.handle(connection);
            if (slot != null) slot.handle(connection);
        } finally {
            replaying = false;
        }
    }

    static boolean near(BlockPos pos, LocalPlayer player, int blocks) {
        return pos.closerThan(player.blockPosition(), blocks);
    }
}
