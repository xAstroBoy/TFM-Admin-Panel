package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Keeps TFM's /crash from freezing or crashing the game, and /rotate from turning your view.
 *
 * <p>What /crash sends (TFM's Command_crash), and how each is told from normal play:
 * <ul>
 *     <li>One packet asking for two billion particles.</li>
 *     <li>Text that repeats itself three times, 50 levels deep, see {@link TextBombs}.</li>
 *     <li>Thousands of empty maps a second, each one kept in memory.</li>
 *     <li>Moves to made-up worlds, marked with a value no real move has.</li>
 * </ul>
 * Its last method is a villager that only crashes an old Meteor Client: nothing to block.
 */
public final class CrashGuard {
    /** More than any effect needs: the game shows 16384 of a kind at most. */
    private static final int MAX_PARTICLES = 20_000;
    /** The parts of a respawn packet's "keep" value that the game uses. */
    private static final int KEEP_BITS = ClientboundRespawnPacket.KEEP_ALL_DATA;
    private static final long NOTICE_GAP_MS = 60_000L;
    private static final long TURN_NOTICE_GAP_MS = 3_000L;

    /** Packets arrive on the network thread. */
    private static final AtomicLong noticedAt = new AtomicLong(), turnNoticedAt = new AtomicLong();

    private CrashGuard() {
    }

    public static boolean enabled() {
        return AdminPresets.get().crashGuard;
    }

    public static void toggle() {
        AdminPresets.get().crashGuard = !enabled();
        AdminPresets.save();
    }

    // ---- /crash. Checked on the network thread, so a flood never reaches the game's queue. ----

    public static boolean blocksParticles(ClientboundLevelParticlesPacket packet) {
        if (packet.count() <= MAX_PARTICLES || !enabled()) return false;
        notice(packet.count() + " particles at once");
        return true;
    }

    /** A map without colors or markers changes nothing on screen; the game would still store it. */
    public static boolean blocksMap(ClientboundMapItemDataPacket packet) {
        return packet.colorPatch().isEmpty() && packet.decorations().isEmpty() && enabled();
    }

    public static boolean blocksRespawn(ClientboundRespawnPacket packet) {
        if ((packet.dataToKeep() & ~KEEP_BITS) == 0 || !enabled()) return false;
        // The server also teleports its target until they leave, which can't be refused from here.
        notice("fake worlds. The server keeps teleporting you and kicks you after 2 minutes: rejoin to end it");
        return true;
    }

    /** Says what was blocked, once a minute at most: one /crash sends many packets. */
    static void notice(String what) {
        long now = System.currentTimeMillis(), last = noticedAt.get();
        if (now - last < NOTICE_GAP_MS || !noticedAt.compareAndSet(last, now)) return;
        TfmAdminPanel.LOGGER.warn("[Crash Guard] Blocked {}", what);
        Minecraft mc = Minecraft.getInstance();
        mc.schedule(() -> {
            if (mc.player == null) return;
            mc.player.sendSystemMessage(Component.literal("[Crash Guard] ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("Blocked a crash: " + what + ".").withStyle(Style.EMPTY.withColor(ChatFormatting.YELLOW))));
        });
    }

    // ---- /rotate ----

    /**
     * True when a turn sent by the server must not happen. The server already turned its own copy
     * of you, so it is told where you really look.
     */
    public static boolean blocksTurn() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        // The game handles the packet again on its own thread.
        if (!mc.isSameThread() || player == null || !enabled()) return false;
        ServerData server = mc.getCurrentServer();
        if (server == null || !ExpelGuard.isTotalFreedom(server.ip)) return false;
        player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(), player.onGround(), player.horizontalCollision));
        long now = System.currentTimeMillis(), last = turnNoticedAt.get();
        if (now - last >= TURN_NOTICE_GAP_MS && turnNoticedAt.compareAndSet(last, now)) {
            TfmAdminPanel.LOGGER.info("[Crash Guard] Blocked a forced turn");
            player.sendOverlayMessage(Component.literal("Blocked /rotate").withStyle(ChatFormatting.GREEN));
        }
        return true;
    }
}
