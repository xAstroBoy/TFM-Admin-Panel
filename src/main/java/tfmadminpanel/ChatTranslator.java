package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates chat with the free service of {@link Translator}. Lines in another language get a button, or with "auto" their
 * translation below them. Only the text is sent, without who wrote it, the names of players online or contacts.
 */
public final class ChatTranslator {
    /** What {@link AdminPresets.Data#chatTranslate} can be. */
    public static final List<String> MODES = List.of("button", "auto", "off");
    static final String BUTTON = " [Translate]";

    /** What the button runs. It never gets to the server, see {@link #click}. It has the text itself, so it works in restored chat too. */
    private static final String COMMAND = "/tfmpanel translate ";
    private static final char SPLIT = '|';
    private static final String HIDDEN = "***";
    private static final int MOST_TEXT = 400, MOST_KEPT = 200, MOST_WAITING = 5;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "TFM chat translator");
        thread.setDaemon(true);
        return thread;
    });
    /** Answers by their text, so a repeated line costs nothing. Only used on the game's thread, as is what follows. */
    private static final Map<String, Translator.Result> KEPT = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Translator.Result> eldest) {
            return size() > MOST_KEPT;
        }
    };
    private static int waiting;
    /** Once the service has had enough for today, "auto" goes back to buttons until the game restarts. */
    private static boolean usedUp;

    private ChatTranslator() {
    }

    public static void register() {
        LoaderPlatform.onModifyGameMessage((message, overlay) -> overlay || message == null ? message : read(message));
    }

    public static String mode() {
        String mode = AdminPresets.get().chatTranslate;
        return MODES.contains(mode) ? mode : MODES.getFirst();
    }

    public static void nextMode() {
        AdminPresets.get().chatTranslate = MODES.get((MODES.indexOf(mode()) + 1) % MODES.size());
        AdminPresets.save();
    }

    private static Component read(Component message) {
        String mode = mode();
        if (mode.equals("off")) return message;
        LineSubject.Written line = LineSubject.written(IntelStore.stripNoise(message.getString()).trim());
        if (line == null || !Languages.foreignChat(line.text())) return message;
        if (mode.equals("auto") && !usedUp && waiting < MOST_WAITING) {
            Minecraft mc = Minecraft.getInstance();
            // After the line itself is in chat.
            mc.schedule(() -> translate(line.name(), line.text(), true));
            return message;
        }
        String command = COMMAND + plain(line.name()).replace(SPLIT, ' ') + SPLIT + plain(line.text());
        return message.copy().append(Component.literal(BUTTON).withStyle(Style.EMPTY
                .withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Shows it in your language, only to you.\nThe text goes to mymemory.translated.net, without names")))));
    }

    /** If the line has something that somebody wrote, in whatever language. */
    static boolean canTranslate(Component message) {
        return LineSubject.written(IntelStore.stripNoise(message.getString()).trim()) != null;
    }

    /** Translates a line because the user asked for it. */
    static void show(Component message) {
        LineSubject.Written line = LineSubject.written(IntelStore.stripNoise(message.getString()).trim());
        if (line != null) translate(line.name(), line.text(), false);
    }

    /** A click in chat. Anyone could hide one in a message, but all it does is translate that text. False leaves it to the game. */
    public static boolean click(ClickEvent event) {
        if (!(event instanceof ClickEvent.RunCommand run) || !run.command().startsWith(COMMAND)) return false;
        String[] parts = run.command().substring(COMMAND.length()).split(Pattern.quote(String.valueOf(SPLIT)), 2);
        if (parts.length == 2) translate(parts[0].trim(), parts[1].trim(), false);
        return true;
    }

    /** @param auto if nobody asked for it, so failing is nothing to talk about */
    private static void translate(String name, String original, boolean auto) {
        Minecraft mc = Minecraft.getInstance();
        String text = original.length() > MOST_TEXT ? original.substring(0, MOST_TEXT) : original;
        String target = Translator.target(mc);
        String key = target + SPLIT + text;
        Translator.Result kept = KEPT.get(key);
        if (kept != null) {
            print(mc, name, original, kept, auto);
            return;
        }
        String safe = SocialCheck.withoutContacts(text);
        boolean contacts = !safe.equals(text);
        String hidden = null;
        boolean several = false;
        if (mc.getConnection() != null) {
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                String player = info.getProfile().name();
                if (player.length() < 3 || !safe.contains(player)) continue;
                String without = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(player) + "(?![A-Za-z0-9_])").matcher(safe).replaceAll(HIDDEN);
                if (without.equals(safe)) continue;
                several |= hidden != null;
                hidden = player;
                safe = without;
            }
        }
        if (safe.replace(HIDDEN, "").isBlank()) return;
        String send = safe;
        // With more than one name the translation may have them in another order.
        String putBack = several || contacts ? null : hidden;
        waiting++;
        WORKER.execute(() -> {
            Translator.Result result;
            try {
                result = Translator.translate(send, target);
            } catch (RuntimeException e) {
                TfmAdminPanel.LOGGER.warn("Could not translate chat", e);
                result = new Translator.Result("The translator can't be reached", Translator.State.FAILED);
            }
            Translator.Result answer = putBack == null ? result
                    : new Translator.Result(result.text().replaceAll("\\*(?: ?\\*){2}", Matcher.quoteReplacement(putBack)), result.state());
            mc.execute(() -> {
                waiting--;
                if (answer.state() == Translator.State.DONE) KEPT.put(key, answer);
                print(mc, name, original, answer, auto);
            });
        });
    }

    private static void print(Minecraft mc, String name, String original, Translator.Result result, boolean auto) {
        if (mc.player == null) return;
        boolean done = result.state() == Translator.State.DONE;
        // The service gives back what it can't translate.
        boolean same = done && result.text().toLowerCase().endsWith(original.toLowerCase());
        if (result.text().equals(Translator.USED_UP)) {
            if (auto && usedUp) return;
            usedUp = true;
        } else if (auto && (!done || same)) {
            return;
        }
        String text = same ? "No translation found" : result.text();
        // The arrow in front also keeps this line from being read as chat.
        mc.player.sendSystemMessage(Component.literal("↳ " + (name.isEmpty() ? "" : name + " ")).withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal(text).withStyle(done && !same ? ChatFormatting.AQUA : ChatFormatting.GRAY))
                .withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(Component.literal(original)))));
    }

    /** Without what the game doesn't allow in a click. */
    private static String plain(@Nullable String text) {
        if (text == null) return "";
        String clean = text.replaceAll("[\\p{Cntrl}§]", "");
        return clean.length() > MOST_TEXT ? clean.substring(0, MOST_TEXT) : clean;
    }
}
