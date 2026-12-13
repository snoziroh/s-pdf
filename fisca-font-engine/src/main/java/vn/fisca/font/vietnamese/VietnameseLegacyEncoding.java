package vn.fisca.font.vietnamese;

import java.util.Locale;

/**
 * The 8-bit Vietnamese encodings that pre-Unicode fonts were built for. A document typed in such a font stores, for
 * each letter, the byte the font draws it at; Word and PDF text extraction hand that byte back as the Windows-1252 (or
 * Latin-1) character with the same code, so ".VnTime" text reads "C\u00e9ng ho\u00b5" where the font shows
 * "C\u1ed9ng ho\u00e0". {@link #decode(String)} turns such text into Unicode.
 *
 * <p>Tables: the "Unicode &amp; Existing Vietnamese Character Encodings" chart of the Vietnamese Unicode project
 * (vietunicode.sourceforge.net/charset, retrieved 13/12/2026), generated, not typed by hand.</p>
 *
 * <ul>
 *     <li>{@link #TCVN3}: TCVN 5712:1993 VN3, the "ABC" fonts (.VnTime, .VnArial ...). One byte per letter; only
 *     lower-case letters with tone marks exist, capitals come from the "H" fonts (.VnTimeH), whose lower-case slots
 *     draw capitals.</li>
 *     <li>{@link #VNI}: VNI for Windows (VNI-Times, VNI-Helve ...). A vowel is followed by one byte holding its
 *     marks; the mark byte's case follows the letter's, but text that mixes them is decoded too.</li>
 *     <li>{@link #VPS} and {@link #VISCII}: one byte per letter, capitals included.</li>
 * </ul>
 */
public enum VietnameseLegacyEncoding {

    TCVN3,
    VNI,
    VPS,
    VISCII;

    /** Byte, Unicode letter. */
    private static final String TCVN3_TABLE = ""
            + "\u00A1\u0102\u00A2\u00C2\u00A3\u00CA\u00A4\u00D4\u00A5\u01A0\u00A6\u01AF\u00A7\u0110\u00A8\u0103\u00A9\u00E2\u00AA\u00EA"
            + "\u00AB\u00F4\u00AC\u01A1\u00AD\u01B0\u00AE\u0111\u00B5\u00E0\u00B6\u1EA3\u00B7\u00E3\u00B8\u00E1\u00B9\u1EA1\u00BB\u1EB1"
            + "\u00BC\u1EB3\u00BD\u1EB5\u00BE\u1EAF\u00C6\u1EB7\u00C7\u1EA7\u00C8\u1EA9\u00C9\u1EAB\u00CA\u1EA5\u00CB\u1EAD\u00CC\u00E8"
            + "\u00CE\u1EBB\u00CF\u1EBD\u00D0\u00E9\u00D1\u1EB9\u00D2\u1EC1\u00D3\u1EC3\u00D4\u1EC5\u00D5\u1EBF\u00D6\u1EC7\u00D7\u00EC"
            + "\u00D8\u1EC9\u00DC\u0129\u00DD\u00ED\u00DE\u1ECB\u00DF\u00F2\u00E1\u1ECF\u00E2\u00F5\u00E3\u00F3\u00E4\u1ECD\u00E5\u1ED3"
            + "\u00E6\u1ED5\u00E7\u1ED7\u00E8\u1ED1\u00E9\u1ED9\u00EA\u1EDD\u00EB\u1EDF\u00EC\u1EE1\u00ED\u1EDB\u00EE\u1EE3\u00EF\u00F9"
            + "\u00F1\u1EE7\u00F2\u0169\u00F3\u00FA\u00F4\u1EE5\u00F5\u1EEB\u00F6\u1EED\u00F7\u1EEF\u00F8\u1EE9\u00F9\u1EF1\u00FA\u1EF3"
            + "\u00FB\u1EF7\u00FC\u1EF9\u00FD\u00FD\u00FE\u1EF5";

    private static final String VPS_TABLE = ""
            + "\u0002\u1EA0\u0003\u1EAC\u0004\u1EB6\u0005\u1EB8\u0006\u1EC6\u0010\u1ECA\u0011\u1ECC\u0012\u1ED8\u0013\u1EE2\u0014\u1EE4"
            + "\u0015\u1EF0\u0019\u1EF4\u001C\u1EAA\u001D\u1EEE\u0080\u00C0\u0081\u1EA2\u0082\u00C3\u0083\u1EA4\u0084\u1EA6\u0085\u1EA8"
            + "\u0086\u1ECD\u0087\u1ED7\u0088\u0102\u0089\u1EBF\u008A\u1EC1\u008B\u1EC3\u008C\u1EC7\u008D\u1EAE\u008E\u1EB0\u008F\u1EB2"
            + "\u0090\u1EBE\u0093\u1EC0\u0094\u1EC2\u0095\u1EC4\u0096\u1ED0\u0097\u1ED2\u0098\u1ED4\u0099\u1ED6\u009A\u00FD\u009B\u1EF7"
            + "\u009C\u1EF5\u009D\u1EDA\u009E\u1EDC\u009F\u1EDE\u00A1\u1EAF\u00A2\u1EB1\u00A3\u1EB3\u00A4\u1EB5\u00A5\u1EB7\u00A6\u1EE0"
            + "\u00A7\u1EDB\u00A8\u00D9\u00A9\u1EDD\u00AA\u1EDF\u00AB\u1EE1\u00AC\u0168\u00AD\u1EE8\u00AE\u1EE3\u00AF\u1EEA\u00B0\u1ED5"
            + "\u00B1\u1EEC\u00B2\u1EF2\u00B3\u1EF8\u00B4\u00CD\u00B5\u00CC\u00B6\u1ED9\u00B7\u1EC8\u00B8\u0128\u00B9\u00D3\u00BA\u1EED"
            + "\u00BB\u1EEF\u00BC\u00D2\u00BD\u1ECE\u00BE\u00D5\u00BF\u1EF1\u00C0\u1EA7\u00C1\u00C1\u00C2\u00C2\u00C3\u1EA5\u00C4\u1EA9"
            + "\u00C5\u1EAB\u00C6\u1EAD\u00C7\u0111\u00C8\u1EBB\u00C9\u00C9\u00CA\u00CA\u00CB\u1EB9\u00CC\u1EC9\u00CD\u1EC5\u00CE\u1ECB"
            + "\u00CF\u1EF9\u00D0\u01AF\u00D1\u1EE6\u00D2\u1ED3\u00D3\u1ED1\u00D4\u00D4\u00D5\u1ECF\u00D6\u01A1\u00D7\u00C8\u00D8\u1EEB"
            + "\u00D9\u1EE9\u00DA\u00DA\u00DB\u0169\u00DC\u01B0\u00DD\u00DD\u00DE\u1EBA\u00E0\u00E0\u00E1\u00E1\u00E2\u00E2\u00E3\u00E3"
            + "\u00E4\u1EA3\u00E5\u1EA1\u00E6\u0103\u00E8\u00E8\u00E9\u00E9\u00EA\u00EA\u00EB\u1EBD\u00EC\u00EC\u00ED\u00ED\u00EF\u0129"
            + "\u00F0\u1EB4\u00F1\u0110\u00F2\u00F2\u00F3\u00F3\u00F4\u00F4\u00F5\u00F5\u00F7\u01A0\u00F8\u1EE5\u00F9\u00F9\u00FA\u00FA"
            + "\u00FB\u1EE7\u00FD\u1EF6\u00FE\u1EBC\u00FF\u1EF3";

    private static final String VISCII_TABLE = ""
            + "\u0002\u1EB2\u0005\u1EB4\u0006\u1EAA\u0014\u1EF6\u0019\u1EF8\u001E\u1EF4\u0080\u1EA0\u0081\u1EAE\u0082\u1EB0\u0083\u1EB6"
            + "\u0084\u1EA4\u0085\u1EA6\u0086\u1EA8\u0087\u1EAC\u0088\u1EBC\u0089\u1EB8\u008A\u1EBE\u008B\u1EC0\u008C\u1EC2\u008D\u1EC4"
            + "\u008E\u1EC6\u008F\u1ED0\u0090\u1ED2\u0091\u1ED4\u0092\u1ED6\u0093\u1ED8\u0094\u1EE2\u0095\u1EDA\u0096\u1EDC\u0097\u1EDE"
            + "\u0098\u1ECA\u0099\u1ECE\u009A\u1ECC\u009B\u1EC8\u009C\u1EE6\u009D\u0168\u009E\u1EE4\u009F\u1EF2\u00A0\u00D5\u00A1\u1EAF"
            + "\u00A2\u1EB1\u00A3\u1EB7\u00A4\u1EA5\u00A5\u1EA7\u00A6\u1EA9\u00A7\u1EAD\u00A8\u1EBD\u00A9\u1EB9\u00AA\u1EBF\u00AB\u1EC1"
            + "\u00AC\u1EC3\u00AD\u1EC5\u00AE\u1EC7\u00AF\u1ED1\u00B0\u1ED3\u00B1\u1ED5\u00B2\u1ED7\u00B3\u1EE0\u00B4\u01A0\u00B5\u1ED9"
            + "\u00B6\u1EDD\u00B7\u1EDF\u00B8\u1ECB\u00B9\u1EF0\u00BA\u1EE8\u00BB\u1EEA\u00BC\u1EEC\u00BD\u01A1\u00BE\u1EDB\u00BF\u01AF"
            + "\u00C0\u00C0\u00C1\u00C1\u00C2\u00C2\u00C3\u00C3\u00C4\u1EA2\u00C5\u0102\u00C6\u1EB3\u00C7\u1EB5\u00C8\u00C8\u00C9\u00C9"
            + "\u00CA\u00CA\u00CB\u1EBA\u00CC\u00CC\u00CD\u00CD\u00CE\u0128\u00CF\u1EF3\u00D0\u0110\u00D1\u1EE9\u00D2\u00D2\u00D3\u00D3"
            + "\u00D4\u00D4\u00D5\u1EA1\u00D6\u1EF7\u00D7\u1EEB\u00D8\u1EED\u00D9\u00D9\u00DA\u00DA\u00DB\u1EF9\u00DC\u1EF5\u00DD\u00DD"
            + "\u00DE\u1EE1\u00DF\u01B0\u00E0\u00E0\u00E1\u00E1\u00E2\u00E2\u00E3\u00E3\u00E4\u1EA3\u00E5\u0103\u00E6\u1EEF\u00E7\u1EAB"
            + "\u00E8\u00E8\u00E9\u00E9\u00EA\u00EA\u00EB\u1EBB\u00EC\u00EC\u00ED\u00ED\u00EE\u0129\u00EF\u1EC9\u00F0\u0111\u00F1\u1EF1"
            + "\u00F2\u00F2\u00F3\u00F3\u00F4\u00F4\u00F5\u00F5\u00F6\u1ECF\u00F7\u1ECD\u00F8\u1EE5\u00F9\u00F9\u00FA\u00FA\u00FB\u0169"
            + "\u00FC\u1EE7\u00FD\u00FD\u00FE\u1EE3\u00FF\u1EEE";

    /** VNI letters stored in one byte: byte, Unicode letter. */
    private static final String VNI_SINGLE = ""
            + "\u00C6\u1EC8\u00CC\u00CC\u00CD\u00CD\u00CE\u1EF4\u00D1\u0110\u00D2\u1ECA\u00D3\u0128\u00D4\u01A0\u00D6\u01AF\u00E6\u1EC9"
            + "\u00EC\u00EC\u00ED\u00ED\u00EE\u1EF5\u00F1\u0111\u00F2\u1ECB\u00F3\u0129\u00F4\u01A1\u00F6\u01B0";

    /** VNI vowel and mark byte, both in lower case, then the lower-case Unicode letter. */
    private static final String VNI_PAIRS = ""
            + "\u0065\u00E0\u1EC1\u0065\u00E1\u1EBF\u0065\u00E2\u00EA\u0065\u00E3\u1EC5\u0065\u00E4\u1EC7\u0065\u00E5\u1EC3\u0065\u00EF"
            + "\u1EB9\u0065\u00F5\u1EBD\u0065\u00F8\u00E8\u0065\u00F9\u00E9\u0065\u00FB\u1EBB\u006F\u00E0\u1ED3\u006F\u00E1\u1ED1\u006F"
            + "\u00E2\u00F4\u006F\u00E3\u1ED7\u006F\u00E4\u1ED9\u006F\u00E5\u1ED5\u006F\u00EF\u1ECD\u006F\u00F5\u00F5\u006F\u00F8\u00F2"
            + "\u006F\u00F9\u00F3\u006F\u00FB\u1ECF\u0075\u00EF\u1EE5\u0075\u00F5\u0169\u0075\u00F8\u00F9\u0075\u00F9\u00FA\u0075\u00FB"
            + "\u1EE7\u0079\u00F5\u1EF9\u0079\u00F8\u1EF3\u0079\u00F9\u00FD\u0079\u00FB\u1EF7\u00F4\u00EF\u1EE3\u00F4\u00F5\u1EE1\u00F4"
            + "\u00F8\u1EDD\u00F4\u00F9\u1EDB\u00F4\u00FB\u1EDF\u00F6\u00EF\u1EF1\u00F6\u00F5\u1EEF\u00F6\u00F8\u1EEB\u00F6\u00F9\u1EE9"
            + "\u00F6\u00FB\u1EED\u0061\u00E0\u1EA7\u0061\u00E1\u1EA5\u0061\u00E2\u00E2\u0061\u00E3\u1EAB\u0061\u00E4\u1EAD\u0061\u00E5"
            + "\u1EA9\u0061\u00E8\u1EB1\u0061\u00E9\u1EAF\u0061\u00EA\u0103\u0061\u00EB\u1EB7\u0061\u00EF\u1EA1\u0061\u00F5\u00E3\u0061"
            + "\u00F8\u00E0\u0061\u00F9\u00E1\u0061\u00FA\u1EB3\u0061\u00FB\u1EA3\u0061\u00FC\u1EB5";

    /** Windows-1252 characters of bytes 0x80-0x9F. */
    private static final String CP1252_HIGH = "\u20AC\u0081\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152"
            + "\u008D\u017D\u008F\u0090\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\u009D"
            + "\u017E\u0178";

    private static final char[] TCVN3_MAP = singles(TCVN3_TABLE);
    private static final char[] VPS_MAP = singles(VPS_TABLE);
    private static final char[] VISCII_MAP = singles(VISCII_TABLE);
    private static final char[] VNI_MAP = singles(VNI_SINGLE);
    /** Lower-case vowel byte * 256 + lower-case mark byte to letter. */
    private static final char[] VNI_COMBINED = new char[256 * 256];
    private static final boolean[] VNI_MARK = new boolean[256];
    private static final boolean[] VNI_VOWEL = new boolean[256];

    static {
        for (int i = 0; i < VNI_PAIRS.length(); i += 3) {
            int vowel = VNI_PAIRS.charAt(i);
            int mark = VNI_PAIRS.charAt(i + 1);
            VNI_COMBINED[vowel * 256 + mark] = VNI_PAIRS.charAt(i + 2);
            VNI_MARK[mark] = true;
            VNI_MARK[upper(mark)] = true;
            VNI_VOWEL[vowel] = true;
            VNI_VOWEL[upper(vowel)] = true;
        }
    }

    /**
     * The byte a character of legacy-encoded text stands for: Latin-1 characters and Windows-1252's 0x80-0x9F
     * characters by their code, symbol-font private-use characters (U+F000-U+F0FF) by their low byte; -1 for anything
     * else, which is kept as it is.
     */
    static int byteOf(char c) {
        if (c <= 0xFF) {
            return c;
        }
        if (c >= 0xF000 && c <= 0xF0FF) {
            return c - 0xF000;
        }
        int high = CP1252_HIGH.indexOf(c);
        return high < 0 ? -1 : 0x80 + high;
    }

    /** Unicode text of legacy-encoded text; characters that are not letters of this encoding are kept. */
    public String decode(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int length = text.length();
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            int b = byteOf(c);
            if (b < 0) {
                out.append(c);
                continue;
            }
            if (this == VNI && VNI_VOWEL[b] && i + 1 < length) {
                int next = byteOf(text.charAt(i + 1));
                if (next >= 0 && VNI_MARK[next]) {
                    char letter = VNI_COMBINED[lower(b) * 256 + lower(next)];
                    if (letter != 0) {
                        boolean capital = lower(b) != b;
                        out.append(capital ? Character.toUpperCase(letter) : letter);
                        i++;
                        continue;
                    }
                }
            }
            char letter = switch (this) {
                case TCVN3 -> TCVN3_MAP[b];
                case VPS -> VPS_MAP[b];
                case VISCII -> VISCII_MAP[b];
                case VNI -> VNI_MAP[b];
            };
            out.append(letter != 0 ? letter : c);
        }
        return out.toString();
    }

    /** Upper-case text as an "H" capitals font draws it. */
    static String capitals(String text) {
        return text.toUpperCase(Locale.ROOT);
    }

    private static int lower(int b) {
        if (b >= 0x41 && b <= 0x5A || b >= 0xC0 && b <= 0xDE) {
            return b + 0x20;
        }
        return b;
    }

    private static int upper(int b) {
        if (b >= 0x61 && b <= 0x7A || b >= 0xE0 && b <= 0xFE) {
            return b - 0x20;
        }
        return b;
    }

    private static char[] singles(String table) {
        char[] map = new char[256];
        for (int i = 0; i < table.length(); i += 2) {
            map[table.charAt(i)] = table.charAt(i + 1);
        }
        return map;
    }
}
