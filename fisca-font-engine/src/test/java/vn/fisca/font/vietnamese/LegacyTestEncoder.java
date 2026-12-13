package vn.fisca.font.vietnamese;

/** Each lower-case Vietnamese letter as its legacy encoding stores it, generated from the same chart as the tables. */
final class LegacyTestEncoder {

    private static final String LETTERS = "àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ";

    private LegacyTestEncoder() {
    }

    static String encode(VietnameseLegacyEncoding encoding, char letter) {
        String all = switch (encoding) {
            case TCVN3 -> "\u00B5\u00B8\u00B6\u00B7\u00B9\u00A8\u00BB\u00BE\u00BC\u00BD\u00C6\u00A9\u00C7\u00CA\u00C8\u00C9\u00CB\u00CC\u00D0\u00CE\u00CF\u00D1\u00AA\u00D2\u00D5\u00D3\u00D4\u00D6\u00D7\u00DD\u00D8\u00DC\u00DE\u00DF\u00E3\u00E1\u00E2\u00E4\u00AB\u00E5\u00E8\u00E6\u00E7\u00E9\u00AC\u00EA\u00ED\u00EB\u00EC\u00EE\u00EF\u00F3\u00F1\u00F2\u00F4\u00AD\u00F5\u00F8\u00F6\u00F7\u00F9\u00FA\u00FD\u00FB\u00FC\u00FE\u00AE";
            case VPS -> "\u00E0\u00E1\u00E4\u00E3\u00E5\u00E6\u00A2\u00A1\u00A3\u00A4\u00A5\u00E2\u00C0\u00C3\u00C4\u00C5\u00C6\u00E8\u00E9\u00C8\u00EB\u00CB\u00EA\u008A\u0089\u008B\u00CD\u008C\u00EC\u00ED\u00CC\u00EF\u00CE\u00F2\u00F3\u00D5\u00F5\u0086\u00F4\u00D2\u00D3\u00B0\u0087\u00B6\u00D6\u00A9\u00A7\u00AA\u00AB\u00AE\u00F9\u00FA\u00FB\u00DB\u00F8\u00DC\u00D8\u00D9\u00BA\u00BB\u00BF\u00FF\u009A\u009B\u00CF\u009C\u00C7";
            case VISCII -> "\u00E0\u00E1\u00E4\u00E3\u00D5\u00E5\u00A2\u00A1\u00C6\u00C7\u00A3\u00E2\u00A5\u00A4\u00A6\u00E7\u00A7\u00E8\u00E9\u00EB\u00A8\u00A9\u00EA\u00AB\u00AA\u00AC\u00AD\u00AE\u00EC\u00ED\u00EF\u00EE\u00B8\u00F2\u00F3\u00F6\u00F5\u00F7\u00F4\u00B0\u00AF\u00B1\u00B2\u00B5\u00BD\u00B6\u00BE\u00B7\u00DE\u00FE\u00F9\u00FA\u00FC\u00FB\u00F8\u00DF\u00D7\u00D1\u00D8\u00E6\u00F1\u00CF\u00FD\u00D6\u00DB\u00DC\u00F0";
            case VNI -> "\u0061\u00F8\u0061\u00F9\u0061\u00FB\u0061\u00F5\u0061\u00EF\u0061\u00EA\u0061\u00E8\u0061\u00E9\u0061\u00FA\u0061\u00FC\u0061\u00EB\u0061\u00E2\u0061\u00E0\u0061\u00E1\u0061\u00E5\u0061\u00E3\u0061\u00E4\u0065\u00F8\u0065\u00F9\u0065\u00FB\u0065\u00F5\u0065\u00EF\u0065\u00E2\u0065\u00E0\u0065\u00E1\u0065\u00E5\u0065\u00E3\u0065\u00E4\u00EC\u00ED\u00E6\u00F3\u00F2\u006F\u00F8\u006F\u00F9\u006F\u00FB\u006F\u00F5\u006F\u00EF\u006F\u00E2\u006F\u00E0\u006F\u00E1\u006F\u00E5\u006F\u00E3\u006F\u00E4\u00F4\u00F4\u00F8\u00F4\u00F9\u00F4\u00FB\u00F4\u00F5\u00F4\u00EF\u0075\u00F8\u0075\u00F9\u0075\u00FB\u0075\u00F5\u0075\u00EF\u00F6\u00F6\u00F8\u00F6\u00F9\u00F6\u00FB\u00F6\u00F5\u00F6\u00EF\u0079\u00F8\u0079\u00F9\u0079\u00FB\u0079\u00F5\u00EE\u00F1";
        };
        int index = LETTERS.indexOf(letter);
        if (encoding != VietnameseLegacyEncoding.VNI) {
            return String.valueOf(all.charAt(index));
        }
        // VNI: walk the sequence, one or two bytes per letter.
        int position = 0;
        for (int i = 0; i < index; i++) {
            position += width(all, position);
        }
        return all.substring(position, position + width(all, position));
    }

    private static int width(String vni, int position) {
        char c = vni.charAt(position);
        return c == 'a' || c == 'e' || c == 'o' || c == 'u' || c == 'y' || c == '\u00F4' || c == '\u00F6'
                ? (position + 1 < vni.length() && isMark(vni.charAt(position + 1)) ? 2 : 1) : 1;
    }

    private static boolean isMark(char c) {
        return "\u00E0\u00E1\u00E2\u00E3\u00E4\u00E5\u00E8\u00E9\u00EA\u00EB\u00EF\u00F5\u00F8\u00F9\u00FA\u00FB\u00FC"
                .indexOf(c) >= 0;
    }
}
