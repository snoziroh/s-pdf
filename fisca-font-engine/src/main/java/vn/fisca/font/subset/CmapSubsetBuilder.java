package vn.fisca.font.subset;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;

/**
 * Builds a fresh 'cmap' mapping the code points the document used to their new subset GIDs. The original cmap is never
 * kept: it points at old GIDs.
 *
 * <ul>
 *   <li>Platform 3 / encoding 1, format 4, for BMP code points (U+FFFF is left out: format 4 ends with the 0xFFFF
 *       sentinel segment). Omitted, with format 12 alone, when it would exceed format 4's 65535-byte limit.</li>
 *   <li>Platform 3 / encoding 10, format 12, with every code point; written when any code point lies beyond the BMP
 *       or when format 4 does not fit.</li>
 * </ul>
 *
 * A run of consecutive code points mapped to consecutive GIDs is one segment/group.
 */
final class CmapSubsetBuilder {

    private static final int FORMAT4_MAX_LENGTH = 0xFFFF;

    private CmapSubsetBuilder() {
    }

    /** Code points are Unicode scalar values; new GIDs are 0..65535. */
    static byte[] build(SortedMap<Integer, Integer> codePointToNewGid) {
        List<int[]> groups = groups(codePointToNewGid, Integer.MAX_VALUE); // {start, end, startGid}
        boolean supplementary = !codePointToNewGid.isEmpty() && codePointToNewGid.lastKey() > 0xFFFF;

        List<int[]> bmp = groups(codePointToNewGid, 0xFFFE);
        int format4Length = 16 + 8 * (bmp.size() + 1);
        byte[] format4 = format4Length <= FORMAT4_MAX_LENGTH ? format4(bmp, format4Length) : null;
        boolean writeFormat12 = supplementary || format4 == null;
        byte[] format12 = writeFormat12 ? format12(groups) : null;

        int tables = (format4 != null ? 1 : 0) + (format12 != null ? 1 : 0);
        int size = 4 + 8 * tables + (format4 != null ? format4.length : 0) + (format12 != null ? format12.length : 0);
        ByteBuffer out = ByteBuffer.allocate(size);
        out.putShort((short) 0).putShort((short) tables);
        int offset = 4 + 8 * tables;
        if (format4 != null) {
            out.putShort((short) 3).putShort((short) 1).putInt(offset);
            offset += format4.length;
        }
        if (format12 != null) {
            out.putShort((short) 3).putShort((short) 10).putInt(offset);
        }
        if (format4 != null) {
            out.put(format4);
        }
        if (format12 != null) {
            out.put(format12);
        }
        return out.array();
    }

    private static List<int[]> groups(SortedMap<Integer, Integer> map, int maxCodePoint) {
        List<int[]> groups = new ArrayList<>();
        int[] current = null;
        for (Map.Entry<Integer, Integer> entry : map.entrySet()) {
            int codePoint = entry.getKey();
            int gid = entry.getValue();
            if (codePoint > maxCodePoint) {
                break;
            }
            if (codePoint < 0 || codePoint > 0x10FFFF || gid < 0 || gid > 0xFFFF) {
                throw new IllegalArgumentException("Invalid cmap entry U+" + Integer.toHexString(codePoint) + " -> "
                        + gid);
            }
            if (current != null && codePoint == current[1] + 1 && gid == current[2] + (codePoint - current[0])) {
                current[1] = codePoint;
            } else {
                current = new int[]{codePoint, codePoint, gid};
                groups.add(current);
            }
        }
        return groups;
    }

    private static byte[] format4(List<int[]> segments, int length) {
        int segCount = segments.size() + 1; // the 0xFFFF sentinel
        int pow = Integer.highestOneBit(segCount);
        ByteBuffer out = ByteBuffer.allocate(length);
        out.putShort((short) 4).putShort((short) length).putShort((short) 0);
        out.putShort((short) (2 * segCount));
        out.putShort((short) (2 * pow));
        out.putShort((short) Integer.numberOfTrailingZeros(pow));
        out.putShort((short) (2 * segCount - 2 * pow));
        for (int[] segment : segments) {
            out.putShort((short) segment[1]);
        }
        out.putShort((short) 0xFFFF);
        out.putShort((short) 0); // reservedPad
        for (int[] segment : segments) {
            out.putShort((short) segment[0]);
        }
        out.putShort((short) 0xFFFF);
        for (int[] segment : segments) {
            out.putShort((short) (segment[2] - segment[0]));
        }
        out.putShort((short) 1);
        for (int i = 0; i < segCount; i++) {
            out.putShort((short) 0); // idRangeOffset: every segment is a plain delta
        }
        return out.array();
    }

    private static byte[] format12(List<int[]> groups) {
        int length = 16 + 12 * groups.size();
        ByteBuffer out = ByteBuffer.allocate(length);
        out.putShort((short) 12).putShort((short) 0).putInt(length).putInt(0).putInt(groups.size());
        for (int[] group : groups) {
            out.putInt(group[0]).putInt(group[1]).putInt(group[2]);
        }
        return out.array();
    }
}
