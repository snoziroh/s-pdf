package vn.fisca.font;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Reads the four names layout and PDF code need. Preference: Windows Unicode English (3,1,0x409), other Windows
 * Unicode, the Unicode platform, then Macintosh Roman (decoded as ISO-8859-1, so only its ASCII range is exact).
 * Records whose string lies outside the table are skipped: a bad name must not make a usable font unreadable.
 */
final class NameTable {

    private static final int NAME_FAMILY = 1;
    private static final int NAME_SUBFAMILY = 2;
    private static final int NAME_FULL = 4;
    private static final int NAME_POSTSCRIPT = 6;

    private NameTable() {
    }

    static FontNames parse(FontDataReader table) {
        if (table.length() < 6) {
            throw new FontFormatException("'name' table is " + table.length() + " bytes");
        }
        table.skip(2); // format
        int count = table.u16();
        int stringOffset = table.u16();
        if ((long) count * 12 > table.remaining()) {
            throw new FontFormatException("'name' declares " + count + " records that do not fit");
        }
        String[] best = new String[7];
        int[] bestRank = new int[7];
        java.util.Arrays.fill(bestRank, Integer.MAX_VALUE);
        for (int i = 0; i < count; i++) {
            int platform = table.u16();
            int encoding = table.u16();
            int language = table.u16();
            int nameId = table.u16();
            int length = table.u16();
            int offset = table.u16();
            if (nameId != NAME_FAMILY && nameId != NAME_SUBFAMILY && nameId != NAME_FULL
                    && nameId != NAME_POSTSCRIPT) {
                continue;
            }
            int rank = rank(platform, encoding, language);
            if (rank < 0 || rank >= bestRank[nameId] || (long) stringOffset + offset + length > table.length()) {
                continue;
            }
            Charset charset = platform == 1 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16BE;
            best[nameId] = new String(table.slice((long) stringOffset + offset, length).bytes(length), charset);
            bestRank[nameId] = rank;
        }
        return new FontNames(orEmpty(best[NAME_FAMILY]), orEmpty(best[NAME_SUBFAMILY]), orEmpty(best[NAME_FULL]),
                orEmpty(best[NAME_POSTSCRIPT]));
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static int rank(int platform, int encoding, int language) {
        if (platform == 3 && encoding == 1 && language == 0x409) {
            return 0;
        }
        if (platform == 3 && (encoding == 1 || encoding == 10)) {
            return 1;
        }
        if (platform == 0) {
            return 2;
        }
        if (platform == 1 && encoding == 0) {
            return 3;
        }
        return -1;
    }
}
