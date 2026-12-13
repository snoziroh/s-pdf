package vn.fisca.pdf.extract;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Widths and built-in encodings of the 14 standard fonts, from the Adobe Core 14 AFM data (see the notice in
 * core14-metrics.txt), and the usual aliases (Arial, TimesNewRoman, CourierNew and their style suffixes).
 */
final class Core14Fonts {

    record Metrics(String name, Map<String, Integer> widthsByGlyph, String[] builtInEncoding, boolean fixedPitch,
                   boolean bold, boolean italic, boolean serif, boolean symbolic) {

        int width(String glyph) {
            Integer width = glyph == null ? null : widthsByGlyph.get(glyph);
            return width == null ? -1 : width;
        }
    }

    private static final Map<String, Metrics> FONTS = load();

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("arial", "Helvetica"),
            Map.entry("arial,bold", "Helvetica-Bold"),
            Map.entry("arial-bold", "Helvetica-Bold"),
            Map.entry("arial,italic", "Helvetica-Oblique"),
            Map.entry("arial-italic", "Helvetica-Oblique"),
            Map.entry("arial,bolditalic", "Helvetica-BoldOblique"),
            Map.entry("arial-bolditalic", "Helvetica-BoldOblique"),
            Map.entry("arialmt", "Helvetica"),
            Map.entry("arial-boldmt", "Helvetica-Bold"),
            Map.entry("arial-italicmt", "Helvetica-Oblique"),
            Map.entry("arial-bolditalicmt", "Helvetica-BoldOblique"),
            Map.entry("timesnewroman", "Times-Roman"),
            Map.entry("timesnewroman,bold", "Times-Bold"),
            Map.entry("timesnewroman,italic", "Times-Italic"),
            Map.entry("timesnewroman,bolditalic", "Times-BoldItalic"),
            Map.entry("timesnewromanps", "Times-Roman"),
            Map.entry("timesnewromanpsmt", "Times-Roman"),
            Map.entry("timesnewromanps-boldmt", "Times-Bold"),
            Map.entry("timesnewromanps-italicmt", "Times-Italic"),
            Map.entry("timesnewromanps-bolditalicmt", "Times-BoldItalic"),
            Map.entry("couriernew", "Courier"),
            Map.entry("couriernew,bold", "Courier-Bold"),
            Map.entry("couriernew,italic", "Courier-Oblique"),
            Map.entry("couriernew,bolditalic", "Courier-BoldOblique"),
            Map.entry("couriernewpsmt", "Courier"),
            Map.entry("symbolmt", "Symbol"),
            Map.entry("helvetica,bold", "Helvetica-Bold"),
            Map.entry("helvetica,italic", "Helvetica-Oblique"),
            Map.entry("helvetica,bolditalic", "Helvetica-BoldOblique"),
            Map.entry("helvetica-italic", "Helvetica-Oblique"),
            Map.entry("helvetica-bolditalic", "Helvetica-BoldOblique"),
            Map.entry("times", "Times-Roman"),
            Map.entry("times-regular", "Times-Roman"),
            Map.entry("times,bold", "Times-Bold"),
            Map.entry("times,italic", "Times-Italic"),
            Map.entry("times,bolditalic", "Times-BoldItalic"),
            Map.entry("courier,bold", "Courier-Bold"),
            Map.entry("courier,italic", "Courier-Oblique"),
            Map.entry("courier,bolditalic", "Courier-BoldOblique"));

    private Core14Fonts() {
    }

    /** Metrics for a base font name (subset prefix already removed), or {@code null} when it is not a standard font. */
    static Metrics find(String baseFont) {
        if (baseFont == null) {
            return null;
        }
        Metrics direct = FONTS.get(baseFont);
        if (direct != null) {
            return direct;
        }
        String alias = ALIASES.get(baseFont.toLowerCase(Locale.ROOT));
        return alias == null ? null : FONTS.get(alias);
    }

    private static Map<String, Metrics> load() {
        Map<String, Metrics> fonts = new HashMap<>();
        try (InputStream in = Core14Fonts.class.getResourceAsStream("core14-metrics.txt")) {
            if (in == null) {
                throw new IllegalStateException("Missing resource core14-metrics.txt");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII));
            String name = null;
            Map<String, Integer> widths = null;
            String[] encoding = null;
            boolean fixed = false;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                if (line.startsWith("font ")) {
                    if (name != null) {
                        fonts.put(name, metrics(name, widths, encoding, fixed));
                    }
                    name = line.substring(5).trim();
                    widths = new HashMap<>();
                    encoding = new String[256];
                    fixed = false;
                    continue;
                }
                if (name == null) {
                    continue;
                }
                if (line.startsWith("IsFixedPitch ")) {
                    fixed = line.endsWith("true");
                    continue;
                }
                char first = line.charAt(0);
                if (first != '-' && !Character.isDigit(first)) {
                    continue; // other AFM header lines
                }
                String[] parts = line.split(" ");
                if (parts.length != 3) {
                    continue;
                }
                int code = Integer.parseInt(parts[0]);
                widths.put(parts[2], Integer.parseInt(parts[1]));
                if (code >= 0 && code < 256) {
                    encoding[code] = parts[2];
                }
            }
            if (name != null) {
                fonts.put(name, metrics(name, widths, encoding, fixed));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(fonts);
    }

    private static Metrics metrics(String name, Map<String, Integer> widths, String[] encoding, boolean fixed) {
        boolean bold = name.contains("Bold");
        boolean italic = name.contains("Italic") || name.contains("Oblique");
        boolean serif = name.startsWith("Times");
        boolean symbolic = name.equals("Symbol") || name.equals("ZapfDingbats");
        return new Metrics(name, Map.copyOf(widths), encoding, fixed, bold, italic, serif, symbolic);
    }
}
