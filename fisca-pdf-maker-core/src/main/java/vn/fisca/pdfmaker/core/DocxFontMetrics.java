package vn.fisca.pdfmaker.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Vertical metrics of the font families a DOCX requests.
 *
 * <p>Text is always drawn with the embedded Noto Sans faces, but Word derives
 * line heights, baselines and underline placement from the requested font.
 * Using that font's metrics keeps vertical layout aligned with Word even when
 * glyph widths differ.</p>
 *
 * <p>Values follow Word's rule: with the OS/2 USE_TYPO_METRICS flag the typo
 * ascender/descender are used, otherwise the Windows ascent/descent plus any
 * extra hhea line gap. The extra leading is placed above the ascent. Numbers
 * are font units of the named fonts divided by units per em.</p>
 */
final class DocxFontMetrics {

    static final Metrics NOTO_SANS = new Metrics(1.069f, 0.293f, 0.100f, 0.050f);

    private static final Map<String, Metrics> FAMILIES = new HashMap<>();

    static {
        // name, ascent, descent, hhea line gap beyond ascent+descent, underline position, thickness, units per em
        register(2048, 1923, 577, 0, -100, 50, "Aptos", "Aptos Display", "Aptos Narrow", "Aptos Light",
                "Aptos SemiBold", "Aptos ExtraBold", "Aptos Black", "Aptos Serif", "Aptos Mono");
        register(2048, 1950, 550, 0, -232, 134, "Calibri", "Calibri Light");
        register(2048, 1946, 455, 0, -125, 116, "Cambria");
        register(2048, 1593, 455, 353, -125, 116, "Cambria Math");
        register(2048, 1825, 443, 87, -223, 100, "Times New Roman");
        register(2048, 1854, 434, 67, -217, 150, "Arial");
        register(2048, 1888, 431, 31, -217, 150, "Arial Narrow");
        register(2048, 1705, 615, 0, -477, 84, "Courier New");
        register(2048, 1888, 430, 0, -220, 102, "Microsoft Sans Serif");
        register(2048, 2210, 514, 0, -178, 119, "Segoe UI Symbol");
        register(256, 220, 36, 0, -17, 19, "MS Gothic", "MS PGothic", "MS UI Gothic");
        register(2048, 2210, 514, 0, -178, 119, "Segoe UI", "Segoe UI Light", "Segoe UI Semibold");
        register(2048, 2049, 423, 0, -170, 130, "Tahoma");
        register(2048, 2059, 430, 0, -180, 120, "Verdana");
        register(2048, 1878, 449, 0, -181, 101, "Georgia");
        register(2048, 1841, 432, 0, -200, 100, "Wingdings");
        register(2048, 2059, 450, 0, -223, 100, "Symbol");
        register(2048, 1884, 514, 0, -266, 144, "Consolas");
        register(2048, 1950, 550, 0, -133, 20, "Candara");
        register(2048, 1950, 550, 0, -154, 102, "Constantia");
        register(2048, 1950, 550, 0, -190, 120, "Corbel");
        register(2048, 1923, 455, 0, -261, 127, "Trebuchet MS");
        register(2048, 2257, 597, 0, -272, 175, "Comic Sans MS");
        register(2048, 1831, 473, 100, -256, 123, "Bookman Old Style");
        register(2048, 2019, 442, 1, -205, 102, "Century");
        register(2048, 1989, 451, 71, -197, 119, "Century Gothic");
        register(2048, 2150, 613, 0, -208, 120, "Palatino Linotype");
        register(2048, 2066, 432, 0, -205, 102, "Impact");
        register(1000, 1069, 293, 0, -100, 50, "Noto Sans");
    }

    private DocxFontMetrics() {
    }

    /**
     * Returns metrics for a requested family, falling back to Noto Sans, the
     * face that is actually drawn.
     */
    static Metrics forFamily(String family) {
        if (family == null) {
            return NOTO_SANS;
        }

        Metrics metrics = FAMILIES.get(family.trim().toLowerCase(Locale.ROOT));

        return metrics == null ? NOTO_SANS : metrics;
    }

    /** Whether the family is an Office font whose metrics are registered here. */
    static boolean known(String family) {
        return family != null && FAMILIES.containsKey(family.trim().toLowerCase(Locale.ROOT));
    }

    private static void register(
            int unitsPerEm,
            int ascent,
            int descent,
            int extraLeading,
            int underlinePosition,
            int underlineThickness,
            String... names
    ) {
        Metrics metrics = new Metrics(
                (ascent + extraLeading) / (float) unitsPerEm,
                descent / (float) unitsPerEm,
                -underlinePosition / (float) unitsPerEm,
                underlineThickness / (float) unitsPerEm
        );

        for (String name : names) {
            FAMILIES.put(name.toLowerCase(Locale.ROOT), metrics);
        }
    }

    /**
     * Em-relative metrics.
     *
     * @param ascent distance from line top to baseline
     * @param descent distance from baseline to line bottom
     * @param underlineOffset distance of the underline top below the baseline
     * @param underlineThickness underline stroke thickness
     */
    record Metrics(
            float ascent,
            float descent,
            float underlineOffset,
            float underlineThickness
    ) {
    }
}
