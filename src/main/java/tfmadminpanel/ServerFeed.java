package tfmadminpanel;

import tfmadminpanel.compat.LoaderPlatform;
import net.minecraft.network.chat.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Captures incoming server/TFM/CoreProtect/chat messages so AdminPanelScreen can display them live. */
public final class ServerFeed {
    public record Entry(String time, Component message, boolean playerChat) {
        public String plain() {
            return message.getString();
        }
    }

    private static final int MAX_ENTRIES = 250;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final List<Entry> ENTRIES = new ArrayList<>();

    private ServerFeed() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (!overlay && message != null) push(message, false);
        });
        LoaderPlatform.onChatMessage(message -> {
            if (message != null) push(message, true);
        });
    }

    private static synchronized void push(Component message, boolean playerChat) {
        String plain = message.getString();
        if (plain == null || plain.isBlank()) return;
        if (!playerChat) MobLimits.read(plain);
        ENTRIES.addFirst(new Entry(LocalTime.now().format(FMT), message, playerChat));
        while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.removeLast();
    }

    public static synchronized List<Entry> snapshot() {
        return new ArrayList<>(ENTRIES);
    }

    public static synchronized void clear() {
        ENTRIES.clear();
    }
}
