package tfmadminpanel;

import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;
import tfmadminpanel.ui.CmdSpyOverlay;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The commands /cmdspy reports, for {@link CmdSpyOverlay}. */
public final class CmdSpyStore {
    public static final class Entry {
        public final String player;
        /** With its slash. */
        public final String command;
        /** The rank the server puts in front of an admin's name, or empty. */
        public final String rank;
        /** If it matches what was set with /cmdspy regex. */
        public final boolean alert;
        public String time;
        /** How often it was run in a row. */
        public int count = 1;
        private long updated;

        private Entry(String player, String command, String rank, boolean alert) {
            this.player = player;
            this.command = command;
            this.rank = rank;
            this.alert = alert;
        }
    }

    /** "Name: /command", with the rank in front for admins. Chat has its names in angle brackets. */
    private static final Pattern LINE = Pattern.compile("^(?:([^<>:]{1,32}) )?([A-Za-z0-9_]{1,16}): (/.*)$", Pattern.DOTALL);
    /** In front of a command that an op's powertool ran. Those of admins aren't shown. */
    public static final String POWERTOOL = "[PT]";
    private static final DateTimeFormatter TIME= DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_ENTRIES = 600;
    private static final long REPEAT_MS = 10_000L;

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static int unread, unreadAlerts;

    private CmdSpyStore() {
    }

    public static void register() {
        LoaderPlatform.onAllowGameMessage((message, overlay) -> {
            if (overlay || message == null) return true;
            Entry entry = capture(message);
            if (entry == null) return true;
            // Only left out of chat while the box shows it instead. Alerts are always in both.
            if (entry.alert || !AdminPresets.get().hideCmdSpyInChat || !CmdSpyOverlay.isOnScreen()) return true;
            // The game only logs what gets to chat, and the macros box lists commands too.
            TfmAdminPanel.LOGGER.info("[System] [CHAT] [CMDSPY] {}", message.getString());
            IntelStore.ingest(message.getString());
            return false;
        });
    }

    private static synchronized @Nullable Entry capture(Component message) {
        Matcher line = LINE.matcher(IntelStore.stripNoise(message.getString()));
        if (!line.matches()) return null;
        String player = line.group(2), command = line.group(3).replace('\n', ' ').strip();
        boolean alert = isAlert(message);
        long now = System.currentTimeMillis();
        unread++;
        if (alert) unreadAlerts++;
        Entry entry = ENTRIES.isEmpty() ? null : ENTRIES.getFirst();
        if (entry != null && entry.player.equals(player) && entry.command.equals(command) && entry.alert == alert && now - entry.updated <= REPEAT_MS) {
            entry.count++;
        } else {
            entry = new Entry(player, command, line.group(1) == null ? "" : line.group(1).strip(), alert);
            ENTRIES.addFirst(entry);
            if (ENTRIES.size() > MAX_ENTRIES) ENTRIES.removeLast();
        }
        entry.time = LocalTime.now().format(TIME);
        entry.updated = now;
        return entry;
    }

    /** The server writes the command in bold for an alert, and never otherwise. */
    private static boolean isAlert(Component message) {
        return !message.getVisualOrderText().accept((index, style, codePoint) -> codePoint != '/' || !style.isBold());
    }

    /** Newest first. */
    public static synchronized List<Entry> snapshot() {
        return new ArrayList<>(ENTRIES);
    }

    public static synchronized int unread() {
        return unread;
    }

    public static synchronized int unreadAlerts() {
        return unreadAlerts;
    }

    public static synchronized void markRead() {
        unread = 0;
        unreadAlerts = 0;
    }

    public static synchronized void clear() {
        ENTRIES.clear();
        markRead();
    }
}
