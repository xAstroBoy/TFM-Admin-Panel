package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Marks every open report as handled: reads all pages of /report list first, then sends one
 * /report handle for each report it read, so reports made meanwhile against other players stay open.
 * Each command waits for the answer to the one before it.
 */
public final class ReportCleaner {
    private enum Step {IDLE, LISTING, HANDLING}

    // The lines of TotalFreedomMod's Command_report.
    private static final Pattern HEADER = Pattern.compile("^Open reports \\((\\d+)\\) • Page (\\d+)/(\\d+)$");
    private static final Pattern ENTRY = Pattern.compile("^\\[✓] (\\S+) reported by (\\S+) .*• Opened .*$", Pattern.DOTALL);
    private static final Pattern PAGES = Pattern.compile("^\\[‹] .*\\[›]$");
    private static final int PER_PAGE = 5;
    /** Discord, where the server keeps the reports, can be slow to answer. */
    private static final int TIMEOUT_TICKS = 30 * 20;
    private static final int MAX_FAILURES = 5;

    private static final Deque<String> TARGETS = new ArrayDeque<>();
    private static Step step = Step.IDLE;
    private static int page, pages, entriesLeft;
    private static int total, handled, failed, failedInRow;
    private static int waited;
    /** Hides the page buttons under the last list, which come after its reports. */
    private static long hidePagesUntil;

    private ReportCleaner() {
    }

    public static void register() {
        LoaderPlatform.onAllowGameMessage((message, overlay) -> overlay || message == null || !read(message.getString().strip()));
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null || !HEADER.matcher(message.getString().strip()).matches()) return message;
            return message.copy().append(Component.literal(" [Handle all]").withStyle(Style.EMPTY
                    .withColor(ChatFormatting.GREEN)
                    .withClickEvent(new ClickEvent.SuggestCommand("/clearreports"))
                    .withHoverEvent(new HoverEvent.ShowText(
                            Component.literal("Mark every open report on all pages as handled (types /clearreports)")))));
        });
        LoaderPlatform.registerClearReportsCommand(ReportCleaner::toggle);
        LoaderPlatform.onClientTick(ReportCleaner::tick);
    }

    /** Starts, or stops when it is already running. */
    public static Component toggle() {
        if (step != Step.IDLE) {
            int left = TARGETS.size();
            boolean listing = step == Step.LISTING;
            step = Step.IDLE;
            TARGETS.clear();
            return line(listing ? "Stopped. No reports were handled." : "Stopped: " + handled + " handled, " + left + " left open.", ChatFormatting.YELLOW);
        }
        if (Minecraft.getInstance().getConnection() == null) return line("Not on a server.", ChatFormatting.RED);
        TARGETS.clear();
        total = handled = failed = failedInRow = 0;
        pages = 1;
        list(1);
        return line("Reading the open reports...", ChatFormatting.GRAY);
    }

    private static void list(int next) {
        step = Step.LISTING;
        page = next;
        entriesLeft = -1;
        waited = 0;
        AdminPresets.enqueue(next == 1 ? "report list" : "report list " + next);
    }

    private static void handleNext() {
        String target = TARGETS.pollFirst();
        if (target == null) {
            finish(null);
            return;
        }
        step = Step.HANDLING;
        waited = 0;
        AdminPresets.enqueue("report handle " + target);
    }

    private static void startHandling() {
        total = TARGETS.size();
        if (total > 0) {
            say(line("Marking " + total + (total == 1 ? " report" : " reports") + " as handled. /clearreports again stops it.", ChatFormatting.GRAY));
        }
        handleNext();
    }

    /** Reads an answer of the server; true hides it from chat. */
    private static boolean read(String text) {
        if (step == Step.IDLE) return hidePages(text);
        if (step == Step.LISTING) {
            Matcher header = HEADER.matcher(text);
            if (header.matches()) {
                int count = Integer.parseInt(header.group(1));
                // Someone else's click on another page is not the answer waited for.
                if (Integer.parseInt(header.group(2)) != page) return false;
                pages = Integer.parseInt(header.group(3));
                entriesLeft = Math.min(PER_PAGE, count - (page - 1) * PER_PAGE);
                waited = 0;
                return true;
            }
            Matcher entry = ENTRY.matcher(text);
            if (entriesLeft > 0 && entry.matches()) {
                // Hidden from chat, so the game's log keeps it.
                TfmAdminPanel.LOGGER.info("[Reports] {}", text);
                TARGETS.addLast(entry.group(1));
                hidePagesUntil = System.currentTimeMillis() + 3000L;
                if (--entriesLeft == 0) {
                    if (page < pages) list(page + 1);
                    else startHandling();
                }
                return true;
            }
            // Others handled reports meanwhile, so there are fewer pages than before.
            if (text.equals("No open reports.") || page > 1 && text.startsWith("Invalid page")) {
                startHandling();
                return true;
            }
            if (text.equals("Could not load open reports.")) {
                finish("The server could not load the reports.");
                return true;
            }
            return hidePages(text);
        }
        if (text.equals("Report handled.")) {
            handled++;
            failedInRow = 0;
            handleNext();
            return true;
        }
        if (text.equals("Report not handled.")) {
            failed++;
            if (++failedInRow >= MAX_FAILURES) finish("The server refused " + MAX_FAILURES + " in a row.");
            else handleNext();
            return true;
        }
        return hidePages(text);
    }

    private static boolean hidePages(String text) {
        return System.currentTimeMillis() < hidePagesUntil && PAGES.matcher(text).matches();
    }

    private static void tick(Minecraft mc) {
        if (step == Step.IDLE) return;
        if (mc.player == null || mc.getConnection() == null) {
            step = Step.IDLE;
            TARGETS.clear();
        } else if (++waited > TIMEOUT_TICKS) {
            finish("The server didn't answer.");
        }
    }

    private static void finish(String problem) {
        step = Step.IDLE;
        TARGETS.clear();
        if (problem != null) {
            say(line(problem + " Stopped after " + handled + (total > 0 ? " of " + total : "") + " handled.", ChatFormatting.RED));
        } else if (total == 0) {
            say(line("No open reports.", ChatFormatting.GREEN));
        } else {
            say(line(handled + " of " + total + " reports marked as handled."
                    + (failed > 0 ? " " + failed + " could not be, or someone else already did." : ""), failed > 0 ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
        }
    }

    private static Component line(String text, ChatFormatting color) {
        return Component.literal("[TFM] ").withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD)
                .append(Component.literal(text).withStyle(Style.EMPTY.withColor(color).withBold(false)));
    }

    private static void say(Component message) {
        Minecraft mc = Minecraft.getInstance();
        // After the message being read, not in the middle of it.
        mc.schedule(() -> {
            if (mc.player != null) mc.player.sendSystemMessage(message);
        });
    }
}
