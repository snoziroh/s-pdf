package vn.fisca.pdf.extract;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** The PDF base encodings (ISO 32000-1 Annex D) as code to glyph name tables of 256 entries. */
final class BaseEncodings {

    static final String STANDARD = "StandardEncoding";
    static final String WIN_ANSI = "WinAnsiEncoding";
    static final String MAC_ROMAN = "MacRomanEncoding";
    static final String SYMBOL = "SymbolEncoding";
    static final String ZAPF_DINGBATS = "ZapfDingbatsEncoding";

    private static final Map<String, String[]> TABLES = load();

    private BaseEncodings() {
    }

    /** A copy of the named table, or {@code null} for an unknown name. */
    static String[] table(String name) {
        String[] table = TABLES.get(name);
        return table == null ? null : table.clone();
    }

    private static Map<String, String[]> load() {
        Map<String, String[]> tables = new HashMap<>();
        try (InputStream in = BaseEncodings.class.getResourceAsStream("encodings.txt")) {
            if (in == null) {
                throw new IllegalStateException("Missing resource encodings.txt");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII));
            String[] current = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                if (line.startsWith("encoding ")) {
                    current = new String[256];
                    tables.put(line.substring(9).trim(), current);
                    continue;
                }
                int space = line.indexOf(' ');
                if (current != null && space > 0) {
                    current[Integer.parseInt(line.substring(0, space))] = line.substring(space + 1).trim();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(tables);
    }
}
