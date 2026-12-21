package tfmadminpanel;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.Locale;

/**
 * Silences server-sent notification sounds tied to Chat Reactions (start, win, timeout).
 * Handles both orderings:
 * - Chat message arrives first -> blocks server notification sounds for the next 1000ms.
 * - Sound packet arrives a few ms before the chat message -> immediately stops that sound on message receipt.
 */
public final class ChatReactionSilencer {
    private static final long MUTE_WINDOW_MS = 1000L;
    private static final long RETRO_STOP_MS = 200L;

    private static volatile long muteUntilMs = 0L;
    private static volatile Identifier lastSoundId;
    private static volatile SoundSource lastSoundSource;
    private static volatile long lastSoundMs = 0L;

    private ChatReactionSilencer() {}

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null || !AdminPresets.get().muteChatReactionSounds) return;
            String plain = IntelStore.stripNoise(message.getString()).trim().toLowerCase(Locale.ROOT);
            if (isChatReactionMessage(plain)) {
                long now = System.currentTimeMillis();
                muteUntilMs = now + MUTE_WINDOW_MS;
                // If the server sent the sound packet just before the chat broadcast, stop it immediately.
                Identifier prevId = lastSoundId;
                SoundSource prevSrc = lastSoundSource;
                if (prevId != null && (now - lastSoundMs) <= RETRO_STOP_MS) {
                    Minecraft mc = Minecraft.getInstance();
                    mc.execute(() -> mc.getSoundManager().stop(prevId, prevSrc));
                }
            }
        });
    }

    public static boolean isChatReactionMessage(String lower) {
        if (lower.isEmpty()) return false;
        if (lower.contains("chat reaction!")) return true;
        if (lower.contains("won the chat reaction")) return true;
        if (lower.contains("nobody won the chat reaction") || lower.contains("no one won the chat reaction")) return true;
        return lower.contains("chat reaction")
                && (lower.contains("to win") || lower.contains("coins") || lower.contains("unscramble")
                || lower.contains("expired") || lower.contains("ended") || lower.contains("time's up"));
    }

    public static boolean shouldBlockSound(Holder<SoundEvent> holder, SoundSource source) {
        if (!AdminPresets.get().muteChatReactionSounds || holder == null) return false;
        Identifier id = holder.unwrapKey().map(k -> k.identifier()).orElseGet(() -> holder.value().location());
        if (id == null) return false;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (!isLikelyNotificationSound(path)) return false;

        long now = System.currentTimeMillis();
        if (now <= muteUntilMs) {
            return true;
        }
        lastSoundId = id;
        lastSoundSource = source;
        lastSoundMs = now;
        return false;
    }

    private static boolean isLikelyNotificationSound(String path) {
        return path.contains("note_block")
                || path.contains("experience_orb")
                || path.contains("levelup")
                || path.contains("ui.toast")
                || path.contains("ui.button")
                || path.contains("block.bell")
                || path.contains("amethyst")
                || path.contains("firework")
                || path.contains("totem")
                || path.contains("villager.yes")
                || path.contains("villager.no")
                || path.contains("villager.celebrate")
                || path.contains("anvil.land")
                || path.contains("ender_dragon")
                || path.contains("wither.spawn");
    }
}
