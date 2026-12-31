package tfmadminpanel;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Rough guesses about the language of a sign. Free of Minecraft types. */
final class Languages {
    /** Japanese in Latin letters is made of these syllables only. */
    private static final Pattern ROMAJI = Pattern.compile("(?:(?:([kstpcgdbzj])(?=\\1))?(?:[kgnhbpmr]y|sh|ch|ts|t?ch|[kgsztdnhbpmyrwjf])?[aeiou]|n(?![aeiou])|[ -])+");
    /** Other languages fit those syllables too ("te amo"), so one of these has to be there as well. */
    private static final Pattern JAPANESE = Pattern.compile("\\b(?:kono|sono|ano|kore|sore|dore|koko|soko|doko|dare|nani|nande|naze|dou\\w*|itsu|boku|watashi|ore|kimi|anata|kimino\\w*|hai|iie|iya|gomen\\w*|arigat\\w+|konnichi\\w*|konnitiwa|ohayou?|sayou?nara|onegai\\w*|suki|kirai|daijoubu|chotto|tabun|baka|kawaii|kakkoii|sugoi|yabai|hosii?|hoshii)\\b"
            + "|(?:desu|desuka|masu|masuka|masen|mashita|masita|shiteru|siteru|teru|nai|tta|tteru|tano|hosii|hoshii|kudasai|kunai|katta)(?:ne|yo|ka|no)?\\b");
    /** Common words that aren't English words too. */
    private static final Pattern COMMON = Pattern.compile("\\b(?:"
            + "hola|que|quien|como|estas?|eres|tienes?|quieres?|quiero|puedes?|donde|porque|gracias|muy|bien|buenas?|buenos|casa|amigos?|amiga|jugar|ayuda|ayudame|soy|para|pero|esto|aqui|hacer|mira|tengo|vamos|novi[ao]"
            + "|ciao|sono|sei|come stai|perche|grazie|questo|questa|voglio|vuoi|puoi|dove|cosa|anche|non|bello|bella|aiuto|quanti|anni|giocare"
            + "|voce|obrigad[oa]|nao|sim|oi|tudo|bem|meu|minha|quer|tenho|namorad[ao]|onde|quantos|anos"
            + "|bonjour|salut|je|tu|il|est|suis|avec|pour|pas|une|dans|merci|oui|cest|jai|mon|ton|habites?|viens|quel|quoi|veux|peux"
            + "|hallo|ich|du|bist|nicht|und|ist|wie|wer|mein|dein|haus|danke|bitte|kannst|willst|hast|wir|ja|nein|habe"
            + "|merhaba|nasilsin|evet|hayir|selam|czesc|jestem|dzieki|hoi|jij|niet|een|apa|kamu|aku|tidak|salam"
            + ")\\b");

    private Languages() {
    }

    /** The code of the language when its letters give it away, or an empty string. */
    static String guess(String text) {
        int[] count = new int[Character.UnicodeScript.values().length];
        int letters = 0;
        for (int c : text.codePoints().filter(Character::isLetter).toArray()) {
            count[Character.UnicodeScript.of(c).ordinal()]++;
            letters++;
        }
        if (letters == 0) return "";
        if (of(count, Character.UnicodeScript.HIRAGANA) + of(count, Character.UnicodeScript.KATAKANA) > 0) return "ja";
        // Some decorate English signs with single foreign letters.
        int most = letters / 2 + 1;
        if (of(count, Character.UnicodeScript.HAN) >= most) return "zh-CN";
        if (of(count, Character.UnicodeScript.HANGUL) >= most) return "ko";
        if (of(count, Character.UnicodeScript.CYRILLIC) >= most) return text.toLowerCase(Locale.ROOT).matches("(?s).*[іїєґ].*") ? "uk" : "ru";
        if (of(count, Character.UnicodeScript.ARABIC) >= most) return "ar";
        if (of(count, Character.UnicodeScript.HEBREW) >= most) return "he";
        if (of(count, Character.UnicodeScript.GREEK) >= most) return "el";
        if (of(count, Character.UnicodeScript.THAI) >= most) return "th";
        if (of(count, Character.UnicodeScript.DEVANAGARI) >= most) return "hi";
        String plain = plain(text);
        return ROMAJI.matcher(plain).matches() && JAPANESE.matcher(plain).find() ? "ja" : "";
    }

    /** If it's likely worth translating. */
    static boolean foreign(String text) {
        if (!guess(text).isEmpty()) return true;
        String plain = plain(text);
        long hits = COMMON.matcher(plain).results().count();
        int words = plain.split(" ").length;
        return hits >= 2 || hits == 1 && words <= 2;
    }

    /** As {@link #foreign}, for chat, where the letters of faces such as ¯\_(ツ)_/¯ say nothing about the language. */
    static boolean foreignChat(String text) {
        return foreign(text.replaceAll("[ツッシノヽヾゞ益皿ಠ]", ""));
    }

    private static int of(int[] count, Character.UnicodeScript script) {
        return count[script.ordinal()];
    }

    private static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replaceAll("['’]", "").replaceAll("[^\\p{L}\\p{N}-]+", " ").trim();
    }
}
