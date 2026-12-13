package vn.fisca.pdf.extract;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Glyph name to Unicode, from the Adobe Glyph List (and the ZapfDingbats list), plus the {@code uniXXXX},
 * {@code uXXXX[XX]} and {@code gXX}/{@code cidXX}-less conventions of the AGL specification.
 */
public final class GlyphList {

    private static final Map<String, String> AGL = load("glyphlist.txt");
    private static final Map<String, String> ZAPF = load("zapfdingbats.txt");

    private GlyphList() {
    }

    /** The Unicode text for a glyph name, or {@code null} when the name maps to nothing known. */
    public static String unicode(String name) {
        return unicode(name, false);
    }

    static String unicode(String name, boolean zapfDingbats) {
        if (name == null || name.isEmpty() || name.equals(".notdef")) {
            return null;
        }
        if (zapfDingbats) {
            String dingbat = ZAPF.get(name);
            if (dingbat != null) {
                return dingbat;
            }
        }
        String known = AGL.get(name);
        if (known != null) {
            return known;
        }
        // AGL specification: drop a suffix after '.', split ligature components on '_'.
        int dot = name.indexOf('.');
        if (dot > 0) {
            return unicode(name.substring(0, dot), zapfDingbats);
        }
        if (name.indexOf('_') > 0) {
            StringBuilder joined = new StringBuilder();
            for (String part : name.split("_")) {
                String piece = unicode(part, zapfDingbats);
                if (piece == null) {
                    return null;
                }
                joined.append(piece);
            }
            return joined.toString();
        }
        if (name.startsWith("uni") && name.length() >= 7 && (name.length() - 3) % 4 == 0) {
            StringBuilder text = new StringBuilder();
            for (int i = 3; i < name.length(); i += 4) {
                int value = hex(name, i, i + 4);
                if (value < 0 || (value >= 0xD800 && value <= 0xDFFF)) {
                    return null;
                }
                text.append((char) value);
            }
            return text.toString();
        }
        if (name.startsWith("u") && name.length() >= 5 && name.length() <= 7) {
            int value = hex(name, 1, name.length());
            if (value >= 0 && value <= 0x10FFFF && (value < 0xD800 || value > 0xDFFF)) {
                return new String(Character.toChars(value));
            }
        }
        return null;
    }

    private static int hex(String text, int from, int to) {
        int value = 0;
        for (int i = from; i < to; i++) {
            int digit = Character.digit(text.charAt(i), 16);
            if (digit < 0 || Character.isLowerCase(text.charAt(i))) {
                return -1;
            }
            value = value * 16 + digit;
        }
        return value;
    }

    private static Map<String, String> load(String resource) {
        Map<String, String> map = new HashMap<>(8192);
        try (InputStream in = GlyphList.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + resource);
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                int semicolon = line.indexOf(';');
                if (semicolon < 0) {
                    continue;
                }
                StringBuilder text = new StringBuilder();
                for (String code : line.substring(semicolon + 1).trim().split(" ")) {
                    text.appendCodePoint(Integer.parseInt(code, 16));
                }
                map.putIfAbsent(line.substring(0, semicolon), text.toString());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(map);
    }
}
