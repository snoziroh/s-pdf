package vn.fisca.font.vietnamese;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A pre-Unicode Vietnamese font recognised by its name, with the encoding its text is stored in and the Unicode family
 * that draws the same letters. Renderers and text extractors call {@link #detect(String)} with the font name of a run
 * and, when it answers, draw or report {@link #toUnicode(String)} in {@link #unicodeFamily()}.
 *
 * <p>Names recognised:</p>
 * <ul>
 *     <li>TCVN3 ("ABC"): ".VnTime", ".VnArial", ".VnTimeH" ...; in PDFs the leading dot is often dropped
 *     ("VnTime", "VnTimeH,Bold"). A name ending in "H" is the capitals variant.</li>
 *     <li>VNI: "VNI-Times", "VNI-Helve", "VNI Times" ...</li>
 *     <li>VPS: "VPS Times", "VPS-Arial" ...</li>
 *     <li>VISCII: any name containing "VISCII".</li>
 * </ul>
 *
 * @param fontName      the name as given
 * @param encoding      how the font's text is stored
 * @param capitals      the font draws every letter as a capital (TCVN3 "H" fonts)
 * @param unicodeFamily the common Unicode family closest in design: Times New Roman, Arial or Courier New
 */
public record VietnameseLegacyFont(String fontName, VietnameseLegacyEncoding encoding, boolean capitals,
                                   String unicodeFamily) {

    private static final Pattern SUBSET_PREFIX = Pattern.compile("^[A-Z]{6}\\+");
    private static final Pattern TCVN3_NAME = Pattern.compile("^[._@]?Vn[A-Z]");
    private static final Pattern VNI_NAME = Pattern.compile("(?i)^@?vni[- _]");
    private static final Pattern VPS_NAME = Pattern.compile("(?i)^@?vps[- _]");
    private static final Pattern STYLE_SUFFIX = Pattern.compile(
            "(?i)[- _]?(bold|italic|oblique|regular|normal|ps|mt)$");

    /** Vietnamese letters outside Latin-1: text that holds one is already Unicode. */
    private static final String UNICODE_ONLY_LETTERS = "ĂăĐđĨĩŨũƠơ"
            + "Ưư";

    /** The legacy font a name belongs to, or empty for any other font. */
    public static Optional<VietnameseLegacyFont> detect(String fontName) {
        if (fontName == null) {
            return Optional.empty();
        }
        String name = SUBSET_PREFIX.matcher(fontName.trim()).replaceFirst("");
        if (name.isEmpty()) {
            return Optional.empty();
        }
        VietnameseLegacyEncoding encoding;
        if (VNI_NAME.matcher(name).find()) {
            encoding = VietnameseLegacyEncoding.VNI;
        } else if (VPS_NAME.matcher(name).find()) {
            encoding = VietnameseLegacyEncoding.VPS;
        } else if (name.toUpperCase(Locale.ROOT).contains("VISCII")) {
            encoding = VietnameseLegacyEncoding.VISCII;
        } else if (TCVN3_NAME.matcher(name).find()) {
            encoding = VietnameseLegacyEncoding.TCVN3;
        } else {
            return Optional.empty();
        }
        String core = core(name);
        boolean capitals = encoding == VietnameseLegacyEncoding.TCVN3 && core.length() > 3
                && core.charAt(core.length() - 1) == 'H' && Character.isLowerCase(core.charAt(core.length() - 2));
        return Optional.of(new VietnameseLegacyFont(fontName, encoding, capitals, unicodeFamily(core)));
    }

    /** Whether {@code fontName} is a legacy Vietnamese font. */
    public static boolean isLegacy(String fontName) {
        return detect(fontName).isPresent();
    }

    /**
     * The Unicode text this font draws for {@code text}. Text that already holds a Vietnamese letter only Unicode has
     * (ă, đ, ơ, ư, ạ ...) was converted earlier while the old font name stayed, so it is returned unchanged.
     */
    public String toUnicode(String text) {
        if (text == null || text.isEmpty() || isUnicodeVietnamese(text)) {
            return text;
        }
        String decoded = encoding.decode(text);
        return capitals ? VietnameseLegacyEncoding.capitals(decoded) : decoded;
    }

    /** Whether {@code text} holds a Vietnamese letter that no 8-bit encoding stores as itself. */
    public static boolean isUnicodeVietnamese(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'Ạ' && c <= 'ỹ' || UNICODE_ONLY_LETTERS.indexOf(c) >= 0) {
                return true;
            }
        }
        return false;
    }

    /** The name without a leading marker, PDF style part (",Bold") or style words. */
    private static String core(String name) {
        String core = name;
        int comma = core.indexOf(',');
        if (comma > 0) {
            core = core.substring(0, comma);
        }
        while (core.startsWith(".") || core.startsWith("_") || core.startsWith("@")) {
            core = core.substring(1);
        }
        String previous;
        do {
            previous = core;
            core = STYLE_SUFFIX.matcher(core).replaceFirst("").trim();
        } while (!core.equals(previous) && !core.isEmpty());
        return core.isEmpty() ? name : core;
    }

    private static String unicodeFamily(String core) {
        String key = core.toLowerCase(Locale.ROOT);
        if (key.contains("cour") || key.contains("mono") || key.contains("typewriter")) {
            return "Courier New";
        }
        String[] sans = {"arial", "helve", "univer", "avant", "avo", "swiss", "linus", "futura", "optima", "sans",
                "tahoma", "verdana", "gothic", "franklin", "black", "lucida"};
        for (String hint : sans) {
            if (key.contains(hint)) {
                return "Arial";
            }
        }
        return "Times New Roman";
    }
}
