package vn.fisca.pdf.writer;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Builds a ToUnicode CMap (ISO 32000-1 section 9.10.3) with one {@code bfchar} entry per CID. Source codes are
 * two-byte; destinations are UTF-16BE, so supplementary characters become surrogate pairs (U+1F600 as D83DDE00).
 * Entries are grouped in blocks of at most {@value #BLOCK_SIZE}, the limit the CMap syntax allows per operator.
 */
final class ToUnicodeCMap {

    static final int BLOCK_SIZE = 100;

    private ToUnicodeCMap() {
    }

    /** @param codePointsByCid code point for each CID; entries below 0 (such as .notdef) are skipped */
    static byte[] build(List<Integer> codePointsByCid) {
        StringBuilder cmap = new StringBuilder(512 + codePointsByCid.size() * 16);
        cmap.append("/CIDInit /ProcSet findresource begin\n")
                .append("12 dict begin\n")
                .append("begincmap\n")
                .append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
                .append("/CMapName /Adobe-Identity-UCS def\n")
                .append("/CMapType 2 def\n")
                .append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
        List<String> lines = new java.util.ArrayList<>();
        for (int cid = 0; cid < codePointsByCid.size(); cid++) {
            int codePoint = codePointsByCid.get(cid);
            if (codePoint < 0) {
                continue;
            }
            lines.add("<%04X> <%s>".formatted(cid, utf16Hex(codePoint)));
        }
        for (int i = 0; i < lines.size(); i += BLOCK_SIZE) {
            int end = Math.min(lines.size(), i + BLOCK_SIZE);
            cmap.append(end - i).append(" beginbfchar\n");
            lines.subList(i, end).forEach(line -> cmap.append(line).append('\n'));
            cmap.append("endbfchar\n");
        }
        cmap.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n");
        return cmap.toString().getBytes(StandardCharsets.US_ASCII);
    }

    static String utf16Hex(int codePoint) {
        if (!Character.isValidCodePoint(codePoint) || (codePoint >= 0xD800 && codePoint <= 0xDFFF)) {
            throw new IllegalArgumentException("Not a Unicode scalar value: " + codePoint);
        }
        if (Character.isSupplementaryCodePoint(codePoint)) {
            return "%04X%04X".formatted((int) Character.highSurrogate(codePoint),
                    (int) Character.lowSurrogate(codePoint));
        }
        return "%04X".formatted(codePoint);
    }
}
