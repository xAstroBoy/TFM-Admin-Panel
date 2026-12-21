package tfmadminpanel;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Integrated Eaglercraft bot detector & tagger (from eagler-bot-tags).
 * Flags players matching all 4 heuristics:
 * 1) Username contains an Eagler bot token ("eagl", "darvler", "vool", "yigg")
 * 2) Offline-mode UUID (v3 of "OfflinePlayer:<name>" or "<name>")
 * 3) High latency (> 100ms)
 * 4) All skin model parts disabled
 */
public final class BotDetector {
    private static final Set<String> NAME_PARTS = Set.of(
            "eagl", "darvler", "darver", "vool", "yigg", "vigg", "yeer", "yeeg", "yeeish", "deev"
    );
    private static final Set<UUID> ALERTED_PLAYERS = new HashSet<>();

    private BotDetector() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(BotDetector::onClientTick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("eaglerbot")
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("autoban")
                                .executes(ctx -> {
                                    AdminPresets.Data data = AdminPresets.get();
                                    data.botAutoBan = !data.botAutoBan;
                                    AdminPresets.save();
                                    ctx.getSource().sendFeedback(Component.literal("Automatic bot banning " + (data.botAutoBan ? "enabled" : "disabled") + ".")
                                            .withStyle(data.botAutoBan ? ChatFormatting.RED : ChatFormatting.GRAY));
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("toggle")
                                .executes(ctx -> {
                                    AdminPresets.Data data = AdminPresets.get();
                                    data.botDetectorEnabled = !data.botDetectorEnabled;
                                    AdminPresets.save();
                                    ctx.getSource().sendFeedback(Component.literal("Eagler bot detector " + (data.botDetectorEnabled ? "enabled" : "disabled") + ".")
                                            .withStyle(data.botDetectorEnabled ? ChatFormatting.GREEN : ChatFormatting.GRAY));
                                    return 1;
                                }))
                )
        );
    }

    public static boolean matches(PlayerInfo entry) {
        return AdminPresets.get().botDetectorEnabled && inspect(entry) != null;
    }

    public static boolean matches(AbstractClientPlayer player) {
        if (!AdminPresets.get().botDetectorEnabled) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return false;
        PlayerInfo entry = mc.getConnection().getPlayerInfo(player.getUUID());
        return entry != null && inspect(entry) != null;
    }

    public static Detection inspect(PlayerInfo entry) {
        if (entry == null || entry.getProfile() == null) return null;
        String username = entry.getProfile().name();
        if (username == null || !containsTargetWord(username)) return null;

        UUID standardOfflineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        UUID usernameOnlyOfflineUuid = UUID.nameUUIDFromBytes(username.getBytes(StandardCharsets.UTF_8));
        UUID profileUuid = entry.getProfile().id();
        if (!(standardOfflineUuid.equals(profileUuid) || usernameOnlyOfflineUuid.equals(profileUuid))) return null;
        if (entry.getLatency() <= 100) return null;

        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return null;
        Player player = client.level.getPlayerByUUID(profileUuid);
        if (player == null) return null;

        boolean anyPartShown = Arrays.stream(PlayerModelPart.values()).anyMatch(player::isModelPartShown);
        if (anyPartShown) return null;
        return new Detection(username, entry.getLatency(), true, true, true, true);
    }

    private static boolean containsTargetWord(String username) {
        String normalized = username.toLowerCase(Locale.ROOT);
        for (String part : NAME_PARTS) {
            if (normalized.contains(part)) return true;
        }
        return false;
    }

    private static void onClientTick(Minecraft client) {
        if (!AdminPresets.get().botDetectorEnabled) return;
        if (client.player == null || client.getConnection() == null) return;

        Set<UUID> onlinePlayers = new HashSet<>();
        for (PlayerInfo entry : client.getConnection().getOnlinePlayers()) {
            UUID id = entry.getProfile().id();
            onlinePlayers.add(id);
            if (!ALERTED_PLAYERS.contains(id)) {
                Detection detection = inspect(entry);
                if (detection != null) {
                    ALERTED_PLAYERS.add(id);
                    sendAlert(client, detection);
                }
            }
        }
        ALERTED_PLAYERS.retainAll(onlinePlayers);
    }

    private static void sendAlert(Minecraft client, Detection detection) {
        if (AdminPresets.get().botAutoBan && client.getConnection() != null) {
            client.getConnection().sendCommand("gtfo -s " + detection.username());
        }

        MutableComponent message = Component.literal("⚠ BOT DETECTED").withStyle(ChatFormatting.RED);
        message.append(Component.literal("\nPlayer: ").withStyle(ChatFormatting.RED));
        message.append(Component.literal(detection.username()).withStyle(ChatFormatting.YELLOW));
        message.append(Component.literal("\nConfidence: ").withStyle(ChatFormatting.RED));
        message.append(Component.literal("87%").withStyle(ChatFormatting.YELLOW));
        message.append(Component.literal("\nMatches: ").withStyle(ChatFormatting.RED));
        message.append(Component.literal("skinparts(yes), name(yes), ping(yes " + detection.ping() + "ms), offline(yes)").withStyle(ChatFormatting.YELLOW));

        String command = "/gtfo -s " + detection.username();
        MutableComponent banButton = Component.literal("\n[ CLICK TO BAN ]")
                .withStyle(Style.EMPTY.withColor(ChatFormatting.RED).withClickEvent(new ClickEvent.RunCommand(command)));
        MutableComponent fillButton = Component.literal("  [ FILL /gtfo ]")
                .withStyle(Style.EMPTY.withColor(ChatFormatting.GOLD).withClickEvent(new ClickEvent.SuggestCommand(command)));
        message.append(banButton).append(fillButton);

        if (client.player != null) {
            client.player.sendSystemMessage(message);
        }
    }

    public record Detection(String username, int ping, boolean usernameMatch, boolean offlineAccount, boolean highPing, boolean skinPartsDisabled) {
    }
}
