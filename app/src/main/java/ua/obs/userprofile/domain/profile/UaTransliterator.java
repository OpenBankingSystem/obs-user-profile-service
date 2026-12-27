package ua.obs.userprofile.domain.profile;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
/** Ukrainian to Latin transliteration of personal names. It may differ from the spelling in a passport. */
public final class UaTransliterator {
    private static final Map<Character, String> COMMON = new HashMap<>();
    private static final Map<Character, String> INITIAL = new HashMap<>();
    private UaTransliterator() { }
    static {
        COMMON.put('а', "a");
        COMMON.put('б', "b");
        COMMON.put('в', "v");
        COMMON.put('г', "h");
        COMMON.put('ґ', "g");
        COMMON.put('д', "d");
        COMMON.put('е', "e");
        COMMON.put('ж', "zh");
        COMMON.put('з', "z");
        COMMON.put('и', "y");
        COMMON.put('і', "i");
        COMMON.put('й', "i");
        COMMON.put('к', "k");
        COMMON.put('л', "l");
        COMMON.put('м', "m");
        COMMON.put('н', "n");
        COMMON.put('о', "o");
        COMMON.put('п', "p");
        COMMON.put('р', "r");
        COMMON.put('с', "s");
        COMMON.put('т', "t");
        COMMON.put('у', "u");
        COMMON.put('ф', "f");
        COMMON.put('х', "kh");
        COMMON.put('ц', "ts");
        COMMON.put('ч', "ch");
        COMMON.put('ш', "sh");
        COMMON.put('щ', "shch");
        COMMON.put('ю', "iu");
        COMMON.put('я', "ia");
        COMMON.put('є', "ie");
        COMMON.put('ї', "i");
        COMMON.put('ь', "");
        COMMON.put('’', "");
        COMMON.put('\'', "");

        INITIAL.put('є', "ye");
        INITIAL.put('ї', "yi");
        INITIAL.put('й', "y");
        INITIAL.put('ю', "yu");
        INITIAL.put('я', "ya");
    }


    public static String name(String input) {
        if (input == null || input.isBlank()) return "";
        String value = Normalizer.normalize(input.strip(), Normalizer.Form.NFC)
                .replace("\u0301", "").replace("\u0300", "").toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder();
        boolean initial = true;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isWhitespace(ch) || "-–—".indexOf(ch) >= 0) {
                char separator = Character.isWhitespace(ch) ? ' ' : '-';
                if (!out.isEmpty() && out.charAt(out.length() - 1) != separator) out.append(separator);
                initial = true;
                continue;
            }
            if ("'’ʼ`ь".indexOf(ch) >= 0) continue;
            String mapped;
            if (ch == 'з' && i + 1 < value.length() && value.charAt(i + 1) == 'г') {
                mapped = "zgh";
                i++;
            } else {
                mapped = initial ? INITIAL.getOrDefault(ch, COMMON.getOrDefault(ch, String.valueOf(ch)))
                        : COMMON.getOrDefault(ch, String.valueOf(ch));
            }
            if (initial && !mapped.isEmpty()) mapped = Character.toUpperCase(mapped.charAt(0)) + mapped.substring(1);
            out.append(mapped);
            initial = false;
        }
        return out.toString();
    }
}
