package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Puts [Ban Name] after a join or leave message if the name looks inappropriate. */
public final class JoinNames {
    private static final Pattern JOIN_LEAVE = Pattern.compile("^(?:\\[[+-]] )?([A-Za-z0-9_]{1,16}) (?:has )?(?:joined|left) the game\\.?$");
    /** How long the server needs to send who's online. */
    private static final int WAIT_TICKS = 100;

    private static @Nullable Object connection;
    private static int ticks;

    private JoinNames() {
    }

    static void register() {
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            Matcher line = JOIN_LEAVE.matcher(IntelStore.stripNoise(message.getString()));
            if (!line.matches() || isMe(line.group(1))) return message;
            String name = line.group(1);
            NameCheck.Verdict verdict = NameCheck.check(name);
            return verdict == null ? message : message.copy().append(button(name, verdict));
        });
        LoaderPlatform.onClientTick(JoinNames::checkOnline);
    }

    /** Those who were on before you have no join message, so the bad names among them are listed once. */
    private static void checkOnline(Minecraft mc) {
        if (mc.getConnection() != connection) {
            connection = mc.getConnection();
            ticks = 0;
        }
        if (connection == null || mc.player == null || mc.hasSingleplayerServer() || ticks > WAIT_TICKS || ticks++ < WAIT_TICKS) return;
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            String name = info.getProfile().name();
            NameCheck.Verdict verdict = isMe(name) ? null : NameCheck.check(name);
            if (verdict == null || !verdict.sure()) continue;
            mc.player.sendSystemMessage(Component.literal("Bad name online: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(name).withStyle(ChatFormatting.YELLOW)).append(button(name, verdict)));
        }
    }

    private static boolean isMe(String name) {
        return name.equalsIgnoreCase(Minecraft.getInstance().getUser().getName());
    }

    /** Bans at once if the name is surely bad. Otherwise the command only goes into chat, for you to send. */
    private static Component button(String name, NameCheck.Verdict verdict) {
        boolean sure = verdict.sure();
        ChatFormatting color = sure ? ChatFormatting.RED : ChatFormatting.YELLOW;
        String command = "/banname " + name + " Inappropriate name";
        if (sure) ClickedCommands.own(command);
        MutableComponent hover = Component.empty()
                .append(Component.literal("This name looks bad: " + verdict.what() + "\n").withStyle(color))
                .append(Component.literal(sure ? "Click to ban the name now:\n" : "Click to put this in chat:\n").withStyle(ChatFormatting.GRAY)).append(command);
        return Component.literal(" [Ban Name: " + verdict.what() + "]").withStyle(Style.EMPTY
                .withColor(color)
                .withBold(sure)
                .withItalic(false)
                .withClickEvent(sure ? new ClickEvent.RunCommand(command) : new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(hover)));
    }
}
