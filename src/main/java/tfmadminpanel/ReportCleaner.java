package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.world.BossEvent;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Marks every open report as handled: reads all pages of /report list first, then sends one
 * /report handle for each report it read, so reports made meanwhile against other players stay open.
 * Each command waits for the answer to the one before it. A bar at the top of the screen shows how
 * far it is; the server's answers go to the game's log instead of chat.
 */
public final class ReportCleaner {
    private enum Step {IDLE, LISTING, HANDLING}

    // The lines of TotalFreedomMod's Command_report.
    private static final Pattern HEADER = Pattern.compile("^Open reports \\((\\d+)\\) • Page (\\d+)/(\\d+)$");
    private static final Pattern ENTRY = Pattern.compile("^\\[✓] (\\S+) reported by (\\S+) .*• Opened .*$", Pattern.DOTALL);
    private static final Pattern PAGES = Pattern.compile("^\\[‹] .*\\[›]$");
    /** Sent to all staff for every report someone handles. */
    private static final Pattern HANDLED_BY = Pattern.compile("^(\\S+) \\(Minecraft\\) handled .+'s report against .+ \\(opened .+\\)\\.$", Pattern.DOTALL);
    private static final UUID BAR = UUID.fromString("7c0f3c3e-5a0c-4f0b-9d5e-2a6b1d7f4e11");
    private static final int PER_PAGE = 5;
    /** Discord, where the server keeps the reports, can be slow to answer. */
    private static final int TIMEOUT_TICKS = 30 * 20;
    private static final int MAX_FAILURES = 5;
    /** The server's answer while its Discord bot, which keeps the reports, is disconnected or refused. */
    private static final String LOAD_FAILED = "Could not load open reports.";
    private static final int MAX_LOAD_TRIES = 6;
    private static final int RETRY_TICKS = 10 * 20;

    private static final Deque<String> TARGETS = new ArrayDeque<>();
    private static Step step = Step.IDLE;
    private static int page, pages, entriesLeft;
    private static int total, handled, failed, failedInRow;
    private static int waited;
    /** Times in a row this page could not be loaded, and the ticks until it is asked for again. */
    private static int loadTries, retryIn;
    /** Hides the page buttons under the last list, which come after its reports. */
    private static long hidePagesUntil;
    /** Hides the staff message of the last report handled, which can come after the answer. */
    private static long hideHandledUntil;

    private ReportCleaner() {
    }

    public static void register() {
        LoaderPlatform.onAllowGameMessage((message, overlay) -> overlay || message == null || !read(message.getString().strip()));
        LoaderPlatform.onModifyGameMessage((message, overlay) -> {
            if (overlay || message == null) return message;
            String text = message.getString().strip();
            if (text.equals(LOAD_FAILED)) {
                return message.copy().append(Component.literal(" The server can't reach its Discord bot, which keeps them. Try again later.")
                        .withStyle(Style.EMPTY.withColor(ChatFormatting.GRAY)));
            }
            if (!HEADER.matcher(text).matches()) return message;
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
            stop();
            return line(listing ? "Stopped. No reports were handled." : "Stopped: " + handled + " handled, " + left + " left open.", ChatFormatting.YELLOW);
        }
        if (Minecraft.getInstance().getConnection() == null) return line("Not on a server.", ChatFormatting.RED);
        TARGETS.clear();
        total = handled = failed = failedInRow = 0;
        pages = 1;
        loadTries = 0;
        list(1);
        return line("Clearing the open reports. /clearreports again stops it.", ChatFormatting.GRAY);
    }

    private static void stop() {
        step = Step.IDLE;
        TARGETS.clear();
        Minecraft.getInstance().gui.hud.getBossOverlay().update(ClientboundBossEventPacket.createRemovePacket(BAR));
    }

    /** Shows the bar, or replaces it. */
    private static void showBar() {
        String text;
        float progress;
        BossEvent.BossBarColor color;
        if (step == Step.HANDLING) {
            int done = handled + failed;
            text = "Clearing reports: " + handled + " cleared, " + (total - done) + " left" + (failed > 0 ? ", " + failed + " failed" : "");
            progress = done / (float) total;
            color = BossEvent.BossBarColor.GREEN;
        } else {
            boolean retrying = loadTries > 0;
            text = retrying ? "Reports: waiting for the server's Discord bot (try " + (loadTries + 1) + " of " + MAX_LOAD_TRIES + ")"
                    : "Reading reports: page " + page + " of " + Math.max(page, pages) + ", " + TARGETS.size() + " found";
            progress = (page - 1) / (float) Math.max(page, pages);
            color = retrying ? BossEvent.BossBarColor.YELLOW : BossEvent.BossBarColor.BLUE;
        }
        // Added anew each time: that replaces the old one, and works when the server cleared all bars.
        Minecraft.getInstance().gui.hud.getBossOverlay().update(ClientboundBossEventPacket.createAddPacket(new LerpingBossEvent(
                BAR, Component.literal(text), Math.clamp(progress, 0f, 1f), color, BossEvent.BossBarOverlay.PROGRESS, false, false, false)));
    }

    private static void list(int next) {
        step = Step.LISTING;
        page = next;
        entriesLeft = -1;
        waited = 0;
        retryIn = 0;
        AdminPresets.enqueue(next == 1 ? "report list" : "report list " + next);
        showBar();
    }

    private static void handleNext() {
        String target = TARGETS.pollFirst();
        if (target == null) {
            finish(null);
            return;
        }
        step = Step.HANDLING;
        waited = 0;
        hideHandledUntil = System.currentTimeMillis() + TIMEOUT_TICKS * 50L;
        AdminPresets.enqueue("report handle " + target);
        showBar();
    }

    private static void startHandling() {
        total = TARGETS.size();
        handleNext();
    }

    /** Reads an answer of the server; true hides it from chat. */
    private static boolean read(String text) {
        if (hideOwnHandled(text)) return true;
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
                loadTries = 0;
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
            if (text.equals(LOAD_FAILED)) {
                if (++loadTries >= MAX_LOAD_TRIES) {
                    finish("The server still can't reach its Discord bot, which keeps the reports. Try again later.");
                } else {
                    // The bot often reconnects by itself.
                    waited = 0;
                    retryIn = RETRY_TICKS;
                    showBar();
                }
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

    /** The staff message about a report of yours; other admins' stay in chat. */
    private static boolean hideOwnHandled(String text) {
        if (System.currentTimeMillis() >= hideHandledUntil) return false;
        Matcher matcher = HANDLED_BY.matcher(text);
        Minecraft mc = Minecraft.getInstance();
        if (!matcher.matches() || mc.player == null || !matcher.group(1).equals(mc.player.getGameProfile().name())) return false;
        TfmAdminPanel.LOGGER.info("[Reports] {}", text);
        return true;
    }

    private static void tick(Minecraft mc) {
        if (step == Step.IDLE) return;
        if (mc.player == null || mc.getConnection() == null) {
            stop();
        } else if (step == Step.LISTING && retryIn > 0) {
            if (--retryIn == 0) list(page);
        } else if (++waited > TIMEOUT_TICKS) {
            finish("The server didn't answer.");
        }
    }

    private static void finish(String problem) {
        stop();
        hideHandledUntil = Math.min(hideHandledUntil, System.currentTimeMillis() + 3000L);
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
