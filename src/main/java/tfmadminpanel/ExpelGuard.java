package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Keeps you in place when someone uses TFM's /expel or the clownfish on you, or against all knockback.
 * Only active on TotalFreedom. The idea comes from the standalone Clownfish Guard mod.
 *
 * <p>How each push looks to the client (from TFM's source):
 * <ul>
 *     <li>/expel: a zero-power explosion right at you, flying turned off, then a push of any strength.</li>
 *     <li>Clownfish: flying turned off, a push of exactly 4, and every "hit" sound in the game at once.</li>
 * </ul>
 */
public final class ExpelGuard {
    public static final List<String> MODES = List.of("off", "expel", "all");

    private static final long WINDOW_MS = 1000L;
    private static final double CLOWNFISH_SPEED = 4.0;
    private static final double EXPLOSION_RANGE_SQR = 4.0 * 4.0;
    /** Different "hit" sounds within a moment before it's a clownfish and not a fight. */
    private static final int BURST_SOUNDS = 3;
    private static final long BURST_GAP_MS = 150L;

    // Only touched on the client thread.
    private static long expelExplosionAt;
    private static long blockedAt;
    private static long burstAt;
    private static long lastHitSoundAt;
    private static long lostFlightAt;
    private static final Set<String> hitSounds = new HashSet<>();

    private ExpelGuard() {
    }

    public static String mode() {
        String mode = AdminPresets.get().knockbackGuard;
        return MODES.contains(mode) ? mode : "off";
    }

    public static Component label() {
        return Component.literal("KB Guard: " + mode().toUpperCase(Locale.ROOT));
    }

    /** Off, then expel and clownfish only, then all knockback. */
    public static void cycle() {
        AdminPresets.get().knockbackGuard = MODES.get((MODES.indexOf(mode()) + 1) % MODES.size());
        AdminPresets.save();
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.sendOverlayMessage(label().copy().withStyle(mode().equals("off") ? ChatFormatting.RED : ChatFormatting.GREEN));
        }
    }

    /** The player to protect, or null when the guard is off, elsewhere, or this isn't the client thread yet. */
    private static LocalPlayer guarded() {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || mc.player == null || mode().equals("off")) return null;
        ServerData server = mc.getCurrentServer();
        return server != null && isTotalFreedom(server.ip) ? mc.player : null;
    }

    static boolean isTotalFreedom(String address) {
        if (address == null) return false;
        String host = address.trim().toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "").replaceFirst("\\.$", "");
        return host.equals("tfreedom.org") || host.endsWith(".tfreedom.org");
    }

    // ---------------------------------------------------------------- packets

    public static void onExplosion(Vec3 center, float radius) {
        LocalPlayer player = guarded();
        if (player != null && radius == 0f && player.position().distanceToSqr(center) <= EXPLOSION_RANGE_SQR) {
            expelExplosionAt = System.currentTimeMillis();
        }
    }

    /** If explosions shouldn't move the player at all. */
    public static boolean blocksExplosions() {
        return guarded() != null && mode().equals("all");
    }

    public static boolean shouldBlockMotion(int entityId, Vec3 movement) {
        LocalPlayer player = guarded();
        if (player == null || player.getId() != entityId) return false;
        long now = System.currentTimeMillis();
        double speed = movement.length();
        // Sent when a gravity gun or a teleport stops you: nothing to guard against.
        if (speed < 1.0E-3) return false;
        boolean expel = now - expelExplosionAt <= WINDOW_MS
                || Math.abs(speed - CLOWNFISH_SPEED) <= 0.005
                || now - burstAt <= WINDOW_MS && speed > 3;
        if (!expel && !mode().equals("all")) return false;
        if (expel) {
            expelExplosionAt = 0;
            blockedAt = now;
            restoreFlight(player, now);
        }
        return true;
    }

    /** Before the packet is applied: remembers that it takes away flight. */
    public static void beforeAbilities(ClientboundPlayerAbilitiesPacket packet) {
        LocalPlayer player = guarded();
        if (player == null) return;
        boolean landed = packet.canFly() && !packet.isFlying() && player.getAbilities().flying;
        lostFlightAt = landed ? System.currentTimeMillis() : 0;
    }

    /** After it was applied, in case the push was already blocked. */
    public static void afterAbilities() {
        LocalPlayer player = guarded();
        long now = System.currentTimeMillis();
        if (player != null && now - blockedAt <= WINDOW_MS / 2) restoreFlight(player, now);
    }

    private static void restoreFlight(LocalPlayer player, long now) {
        if (lostFlightAt == 0 || now - lostFlightAt > WINDOW_MS || !player.getAbilities().mayfly) return;
        lostFlightAt = 0;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
    }

    /** Cuts off the clownfish's wall of noise after its first few sounds. */
    public static boolean shouldBlockSound(ClientboundSoundPacket packet) {
        if (packet.getSource() != SoundSource.MASTER) return false;
        LocalPlayer player = guarded();
        if (player == null || player.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) > 36) return false;
        String sound = packet.getSound().value().location().toString();
        if (!sound.contains("hit")) return false;
        long now = System.currentTimeMillis();
        if (now - lastHitSoundAt > BURST_GAP_MS) hitSounds.clear();
        lastHitSoundAt = now;
        hitSounds.add(sound);
        if (hitSounds.size() < BURST_SOUNDS) return false;
        burstAt = now;
        return true;
    }
}
