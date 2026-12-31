package tfmadminpanel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import tfmadminpanel.SignBookSpyStore.Entry;
import tfmadminpanel.SignBookViews.BookView;
import tfmadminpanel.SignBookViews.SignView;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Translates a spied sign or book with MyMemory, which is free and needs no key. Only when the user asks for it, because the
 * text leaves the computer: without the writer's name, contacts or anything about where it is.
 */
public final class Translator {
    /** What there is to say about an entry's translation. */
    public record Result(String text, State state) {
    }

    public enum State {
        WAITING, DONE, FAILED
    }

    private static final String SERVICE = "https://api.mymemory.translated.net/get";
    /** The service takes 500 characters at a time. */
    private static final int PART = 450, MAX_PARTS = 4;

    static final String USED_UP = "The free translations for today are used up";

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private Translator() {
    }

    /** Whether the entry looks like it isn't in English. */
    public static boolean worthIt(Entry entry) {
        if (entry.foreign == null) entry.foreign = Languages.foreign(String.join(" ", GroomDetector.addedLines(entry.summary)));
        return entry.foreign;
    }

    /** Shows the translation with the entry once it's here, or takes it away again. */
    public static void toggle(Entry entry) {
        Result now = entry.translation;
        if (now != null) {
            if (now.state() != State.WAITING) entry.translation = null;
            return;
        }
        String text = source(entry);
        if (text.isBlank()) return;
        Minecraft mc = Minecraft.getInstance();
        String target = target(mc);
        Result waiting = new Result("Translating", State.WAITING);
        entry.translation = waiting;
        CompletableFuture.supplyAsync(() -> translate(text, target)).exceptionally(e -> {
            TfmAdminPanel.LOGGER.warn("Could not translate", e);
            return new Result("The translator can't be reached", State.FAILED);
        }).thenAccept(result -> mc.execute(() -> {
            if (entry.translation != waiting) return;
            entry.translation = result;
            if (result.state() == State.DONE) SignBookSpyStore.checkTranslation(entry, result.text());
        }));
    }

    /** All of the sign or book if the server sent it, else the part in the message. */
    private static String source(Entry entry) {
        List<String> lines = new ArrayList<>();
        if (SignBookViews.complete(entry)) {
            switch (SignBookViews.latest(entry)) {
                case SignView sign -> Stream.of(sign.front(), sign.back()).forEach(side -> side.getMessages(false).forEach(line -> lines.add(line.getString())));
                case BookView book -> book.pages().stream().map(Component::getString).forEach(lines::add);
            }
        } else {
            lines.addAll(GroomDetector.addedLines(entry.summary));
        }
        String text = IntelStore.stripNoise(String.join(" ", lines)).replaceAll("\\s+", " ").trim();
        return SocialCheck.withoutContacts(text).replaceAll("(?i)" + Pattern.quote(entry.player), "***");
    }

    /** The language the game is in. */
    static String target(Minecraft mc) {
        String code = mc.getLanguageManager().getSelected().split("_")[0].toLowerCase(Locale.ROOT);
        if (code.equals("zh")) return "zh-CN";
        return List.of(Locale.getISOLanguages()).contains(code) && code.length() == 2 ? code : "en";
    }

    /** Waits for the answer, so never on the game's own thread. */
    static Result translate(String text, String target) {
        String source = Languages.guess(text);
        if (source.equals(target)) return new Result("Already in " + name(target), State.FAILED);
        StringBuilder out = new StringBuilder();
        for (String part : parts(text)) {
            JsonObject answer;
            try {
                answer = ask(part, source.isEmpty() ? "autodetect" : source, target);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Result("Stopped", State.FAILED);
            }
            JsonObject data = answer.has("responseData") && answer.get("responseData").isJsonObject() ? answer.getAsJsonObject("responseData") : new JsonObject();
            String translated = data.has("translatedText") && !data.get("translatedText").isJsonNull() ? unescape(data.get("translatedText").getAsString()) : "";
            String status = answer.has("responseStatus") ? answer.get("responseStatus").getAsString() : "";
            if (!status.equals("200") || translated.isBlank()) {
                String why = translated.toUpperCase(Locale.ROOT);
                if (why.contains("DISTINCT LANGUAGES")) return new Result("Looks like " + name(target) + " already, or the language isn't clear", State.FAILED);
                if (status.equals("429") || why.contains("ALL AVAILABLE FREE TRANSLATIONS")) return new Result(USED_UP, State.FAILED);
                return new Result("The translator has no answer for this", State.FAILED);
            }
            if (source.isEmpty() && data.has("detectedLanguage") && !data.get("detectedLanguage").isJsonNull()) source = data.get("detectedLanguage").getAsString();
            out.append(out.isEmpty() ? "" : " ").append(translated);
        }
        return new Result((source.isEmpty() ? "" : name(source) + ": ") + out, State.DONE);
    }

    private static JsonObject ask(String text, String source, String target) throws IOException, InterruptedException {
        String query = "?q=" + URLEncoder.encode(text, StandardCharsets.UTF_8) + "&langpair=" + URLEncoder.encode(source + "|" + target, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(SERVICE + query)).timeout(Duration.ofSeconds(12)).GET().build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 429) {
            JsonObject limit = new JsonObject();
            limit.addProperty("responseStatus", "429");
            return limit;
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    /** Cut between words, so each part is short enough. */
    private static List<String> parts(String text) {
        List<String> out = new ArrayList<>();
        String rest = text;
        while (!rest.isEmpty() && out.size() < MAX_PARTS) {
            int end = rest.length();
            if (end > PART) {
                end = rest.lastIndexOf(' ', PART);
                if (end <= 0) end = PART;
            }
            out.add(rest.substring(0, end).trim());
            rest = rest.substring(end).trim();
        }
        return out;
    }

    private static String name(String code) {
        String name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH);
        return name.isEmpty() ? code : name;
    }

    private static String unescape(String text) {
        Matcher number = Pattern.compile("&#(\\d{1,6});").matcher(text);
        return number.replaceAll(m -> Matcher.quoteReplacement(Character.toString(Integer.parseInt(m.group(1)))))
                .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }
}
