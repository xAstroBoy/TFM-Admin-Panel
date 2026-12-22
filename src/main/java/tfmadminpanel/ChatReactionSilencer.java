package tfmadminpanel;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.Locale;

/**
 * Silences server-sent sounds tied to Chat Reactions (start, win, timeout).
 * Blocks any non-movement server sound played at the player within 1000ms of a Chat Reaction message,
 * and also retroactively stops sounds that arrived up to 250ms before the chat message.
 */
public final class ChatReactionSilencer {
    private static final long MUTE_WINDOW_MS = 1000L;
    private static final long RETRO_STOP_MS = 250L;

    private record RecentSound(Identifier id, SoundSource source, long timeMs) {}

    private static volatile long muteUntilMs = 0L;
    private static final RecentSound[] RECENT = new RecentSound[6];
    private static int recentIdx = 0;

    private ChatReactionSilencer() {}

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null || !AdminPresets.get().muteChatReactionSounds) return;
            String plain = IntelStore.stripNoise(message.getString()).replace('\n', ' ').trim().toLowerCase(Locale.ROOT);
            if (isChatReactionMessage(plain)) {
                long now = System.currentTimeMillis();
                muteUntilMs = now + MUTE_WINDOW_MS;
                stopRecentSounds(now);
            }
        });
    }

    private static void stopRecentSounds(long now) {
        Minecraft mc = Minecraft.getInstance();
        synchronized (RECENT) {
            for (int i = 0; i < RECENT.length; i++) {
                RecentSound rs = RECENT[i];
                if (rs != null && (now - rs.timeMs) <= RETRO_STOP_MS) {
                    RECENT[i] = null;
                    mc.execute(() -> mc.getSoundManager().stop(rs.id, rs.source));
                    TfmAdminPanel.LOGGER.info("[ChatReactionSilencer] Stopped recent sound: {} ({})", rs.id, rs.source);
                }
            }
        }
    }

    public static boolean isChatReactionMessage(String lower) {
        if (lower.isEmpty()) return false;
        if (lower.contains("chat reaction") || lower.contains("math reaction")
                || lower.contains("word reaction") || lower.contains("trivia reaction")
                || lower.startsWith("reaction!")) {
            return true;
        }
        if (lower.contains("solve ") && lower.contains("= ?")) return true;
        return lower.contains("to win!") && (lower.contains("type ") || lower.contains("unscramble ") || lower.contains("hover "));
    }

    public static boolean shouldBlockSound(Holder<SoundEvent> holder, SoundSource source, double x, double y, double z, boolean hasPos) {
        if (!AdminPresets.get().muteChatReactionSounds || holder == null) return false;
        Identifier id = holder.unwrapKey().map(k -> k.identifier()).orElseGet(() -> holder.value().location());
        if (id == null) return false;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (isIgnoredAmbientOrMovement(path)) return false;

        // Only consider sounds directed at the player (plugin playSound uses player location or MASTER/UI/PLAYERS)
        if (hasPos && source != SoundSource.MASTER && source != SoundSource.UI) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                double dx = x - mc.player.getX();
                double dy = y - mc.player.getY();
                double dz = z - mc.player.getZ();
                if (dx * dx + dy * dy + dz * dz > 16.0) {
                    return false;
                }
            }
        }

        long now = System.currentTimeMillis();
        if (now <= muteUntilMs) {
            TfmAdminPanel.LOGGER.info("[ChatReactionSilencer] Blocked sound: {} ({})", id, source);
            return true;
        }
        synchronized (RECENT) {
            RECENT[recentIdx] = new RecentSound(id, source, now);
            recentIdx = (recentIdx + 1) % RECENT.length;
        }
        return false;
    }

    private static boolean isIgnoredAmbientOrMovement(String path) {
        return path.contains(".step")
                || path.contains(".swim")
                || path.contains(".splash")
                || path.contains(".fall")
                || path.contains(".break")
                || path.contains(".place")
                || path.contains(".hit")
                || path.contains("ambient.")
                || path.contains("weather.");
    }
}
