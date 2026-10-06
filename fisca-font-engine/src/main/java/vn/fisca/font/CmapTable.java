package vn.fisca.font;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The 'cmap' table reduced to one Unicode subtable. Supported formats: 4 (BMP) and 12 (full Unicode). The subtable is
 * chosen by preference, never by position: Microsoft UCS-4 (3,10), then Unicode full repertoire (0,4)/(0,6), then
 * Microsoft BMP (3,1), then other Unicode platform encodings; format 12 wins ties. Subtables of other formats and
 * non-Unicode encodings are ignored. A lookup that finds no mapping returns 0, the .notdef glyph.
 */
public final class CmapTable {

    /** Maps a Unicode code point to a glyph id, 0 when unmapped. */
    public interface Subtable {
        int format();

        int platformId();

        int encodingId();

        int glyphId(int codePoint);
    }

    private final Subtable unicode;

    private CmapTable(Subtable unicode) {
        this.unicode = unicode;
    }

    public Subtable unicode() {
        return unicode;
    }

    private record Candidate(int platform, int encoding, long offset, int format, int rank) {
    }

    static CmapTable parse(FontDataReader table) {
        if (table.length() < 4) {
            throw new FontFormatException("'cmap' table is " + table.length() + " bytes");
        }
        table.skip(2); // version
        int count = table.u16();
        if ((long) count * 8 > table.remaining()) {
            throw new FontFormatException("'cmap' declares " + count + " encoding records that do not fit");
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int platform = table.u16();
            int encoding = table.u16();
            long offset = table.u32();
            int rank = rank(platform, encoding);
            if (rank < 0 || offset + 2 > table.length()) {
                continue;
            }
            int format = table.u16At(offset);
            if (format == 4 || format == 12) {
                candidates.add(new Candidate(platform, encoding, offset, format, rank));
            }
        }
        candidates.sort(Comparator.comparingInt(Candidate::rank).thenComparing(c -> c.format() == 12 ? 0 : 1));
        FontFormatException firstFailure = null;
        for (Candidate candidate : candidates) {
            try {
                FontDataReader sub = table.slice(candidate.offset(), table.length() - candidate.offset());
                Subtable subtable = candidate.format() == 4
                        ? Format4.parse(sub, candidate.platform(), candidate.encoding())
                        : Format12.parse(sub, candidate.platform(), candidate.encoding());
                return new CmapTable(subtable);
            } catch (FontFormatException e) {
                if (firstFailure == null) {
                    firstFailure = e;
                }
            }
        }
        if (firstFailure != null) {
            throw new FontFormatException("No usable Unicode 'cmap' subtable: " + firstFailure.getMessage(),
                    firstFailure);
        }
        throw new FontFormatException("The font has no Unicode 'cmap' subtable of format 4 or 12");
    }

    /** Lower is better; -1 means not a Unicode encoding. */
    private static int rank(int platform, int encoding) {
        if (platform == 3 && encoding == 10) {
            return 0;
        }
        if (platform == 0 && (encoding == 4 || encoding == 6)) {
            return 1;
        }
        if (platform == 3 && encoding == 1) {
            return 2;
        }
        if (platform == 0 && encoding <= 3) {
            return 3 + (encoding == 3 ? 0 : 1);
        }
        return -1;
    }

    private static final class Format4 implements Subtable {

        private final int platform;
        private final int encoding;
        private final FontDataReader sub;
        private final int segCount;
        private final int[] endCodes;
        private final int[] startCodes;
        private final int[] idDeltas;
        private final int[] idRangeOffsets;

        private Format4(int platform, int encoding, FontDataReader sub, int segCount, int[] endCodes,
                        int[] startCodes, int[] idDeltas, int[] idRangeOffsets) {
            this.platform = platform;
            this.encoding = encoding;
            this.sub = sub;
            this.segCount = segCount;
            this.endCodes = endCodes;
            this.startCodes = startCodes;
            this.idDeltas = idDeltas;
            this.idRangeOffsets = idRangeOffsets;
        }

        static Format4 parse(FontDataReader sub, int platform, int encoding) {
            if (sub.length() < 16) {
                throw new FontFormatException("cmap format 4 subtable is truncated");
            }
            int segCountX2 = sub.u16At(6);
            if (segCountX2 == 0 || (segCountX2 & 1) != 0) {
                throw new FontFormatException("cmap format 4 segCountX2 " + segCountX2 + " is zero or odd");
            }
            int segCount = segCountX2 / 2;
            if (16L + 8L * segCount > sub.length()) {
                throw new FontFormatException("cmap format 4 declares " + segCount + " segments that do not fit");
            }
            int[] ends = new int[segCount];
            int[] starts = new int[segCount];
            int[] deltas = new int[segCount];
            int[] rangeOffsets = new int[segCount];
            for (int i = 0; i < segCount; i++) {
                ends[i] = sub.u16At(14 + 2L * i);
                starts[i] = sub.u16At(16 + 2L * segCount + 2L * i);
                deltas[i] = sub.i16At(16 + 4L * segCount + 2L * i);
                rangeOffsets[i] = sub.u16At(16 + 6L * segCount + 2L * i);
                if (starts[i] > ends[i]) {
                    throw new FontFormatException("cmap format 4 segment " + i + " starts after it ends");
                }
                if (i > 0 && ends[i] < ends[i - 1]) {
                    throw new FontFormatException("cmap format 4 end codes are not in ascending order");
                }
            }
            return new Format4(platform, encoding, sub, segCount, ends, starts, deltas, rangeOffsets);
        }

        @Override
        public int format() {
            return 4;
        }

        @Override
        public int platformId() {
            return platform;
        }

        @Override
        public int encodingId() {
            return encoding;
        }

        @Override
        public int glyphId(int codePoint) {
            if (codePoint < 0 || codePoint > 0xFFFF) {
                return 0;
            }
            int low = 0;
            int high = segCount - 1;
            int segment = -1;
            while (low <= high) { // first segment whose end code is >= codePoint
                int mid = (low + high) >>> 1;
                if (endCodes[mid] >= codePoint) {
                    segment = mid;
                    high = mid - 1;
                } else {
                    low = mid + 1;
                }
            }
            if (segment < 0 || startCodes[segment] > codePoint) {
                return 0;
            }
            int rangeOffset = idRangeOffsets[segment];
            if (rangeOffset == 0) {
                return (codePoint + idDeltas[segment]) & 0xFFFF;
            }
            long address = 16L + 6L * segCount + 2L * segment + rangeOffset + 2L * (codePoint - startCodes[segment]);
            if (address + 2 > sub.length()) {
                return 0; // a damaged range offset is treated as unmapped rather than failing every lookup
            }
            int glyph = sub.u16At(address);
            return glyph == 0 ? 0 : (glyph + idDeltas[segment]) & 0xFFFF;
        }
    }

    private static final class Format12 implements Subtable {

        private final int platform;
        private final int encoding;
        private final int[] starts;
        private final int[] ends;
        private final int[] startGlyphs;

        private Format12(int platform, int encoding, int[] starts, int[] ends, int[] startGlyphs) {
            this.platform = platform;
            this.encoding = encoding;
            this.starts = starts;
            this.ends = ends;
            this.startGlyphs = startGlyphs;
        }

        static Format12 parse(FontDataReader sub, int platform, int encoding) {
            if (sub.length() < 16) {
                throw new FontFormatException("cmap format 12 subtable is truncated");
            }
            long groups = sub.u32At(12);
            if (groups * 12 > sub.length() - 16L) {
                throw new FontFormatException("cmap format 12 declares " + groups + " groups that do not fit");
            }
            int count = (int) groups;
            int[] starts = new int[count];
            int[] ends = new int[count];
            int[] glyphs = new int[count];
            for (int i = 0; i < count; i++) {
                long base = 16L + 12L * i;
                long start = sub.u32At(base);
                long end = sub.u32At(base + 4);
                long glyph = sub.u32At(base + 8);
                if (end < start || end > 0x10FFFF || glyph > 0xFFFFFF) {
                    throw new FontFormatException("cmap format 12 group " + i + " is invalid");
                }
                if (i > 0 && start <= ends[i - 1]) {
                    throw new FontFormatException("cmap format 12 groups are not sorted and disjoint");
                }
                starts[i] = (int) start;
                ends[i] = (int) end;
                glyphs[i] = (int) glyph;
            }
            return new Format12(platform, encoding, starts, ends, glyphs);
        }

        @Override
        public int format() {
            return 12;
        }

        @Override
        public int platformId() {
            return platform;
        }

        @Override
        public int encodingId() {
            return encoding;
        }

        @Override
        public int glyphId(int codePoint) {
            int low = 0;
            int high = starts.length - 1;
            while (low <= high) {
                int mid = (low + high) >>> 1;
                if (codePoint < starts[mid]) {
                    high = mid - 1;
                } else if (codePoint > ends[mid]) {
                    low = mid + 1;
                } else {
                    return startGlyphs[mid] + (codePoint - starts[mid]);
                }
            }
            return 0;
        }
    }
}
