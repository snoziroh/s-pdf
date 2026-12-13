package vn.fisca.font;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * A TrueType collection ({@code ttcf}) read for discovery only: the member directory plus the identity and coverage
 * of each member. Members are plain SFNT fonts whose table offsets are absolute in the collection file, so they go
 * through the same {@link SfntFont} directory parser as standalone fonts. {@link FontFaces} does not load a collection
 * directly; a member is drawn by {@linkplain #extract(int) extracting} it as a standalone TrueType font first.
 */
public final class TrueTypeCollection {

    /** Most members accepted. Real collections hold 2-20; the bound keeps untrusted counts from sizing anything. */
    public static final int MAX_MEMBERS = 256;
    /** Bytes from the start of a collection that always contain a valid header, whatever its member count. */
    public static final int MAX_HEADER_BYTES = 12 + 4 * MAX_MEMBERS;

    private static final long TTCF = 0x74746366L;

    /** The validated {@code ttcf} header: version and member offsets. */
    public static final class Header {

        private final int majorVersion;
        private final int minorVersion;
        private final long[] memberOffsets;

        private Header(int majorVersion, int minorVersion, long[] memberOffsets) {
            this.majorVersion = majorVersion;
            this.minorVersion = minorVersion;
            this.memberOffsets = memberOffsets;
        }

        /**
         * @param prefix   the first bytes of the file; at least the header ({@link #MAX_HEADER_BYTES} always suffice)
         * @param fileSize the size of the whole file, against which member offsets are checked
         * @throws FontFormatException for a bad tag or version, a member count outside 1..{@link #MAX_MEMBERS}, a
         *         truncated header, or a duplicate, header-internal or out-of-file member offset
         */
        public static Header parse(byte[] prefix, long fileSize) {
            if (prefix.length < 12) {
                throw new FontFormatException(
                        "Truncated collection: " + prefix.length + " bytes is smaller than a ttcf header");
            }
            FontDataReader reader = FontDataReader.of(prefix);
            if (reader.u32() != TTCF) {
                throw new FontFormatException("Not a TrueType collection: bad 'ttcf' tag");
            }
            long version = reader.u32();
            long major = version >>> 16;
            long minor = version & 0xFFFF;
            if ((major != 1 && major != 2) || minor != 0) {
                throw new FontFormatException("Unsupported ttcf version " + major + "." + minor);
            }
            long numFonts = reader.u32();
            if (numFonts < 1 || numFonts > MAX_MEMBERS) {
                throw new FontFormatException("Collection member count " + numFonts + " outside 1.." + MAX_MEMBERS);
            }
            long headerEnd = 12L + 4L * numFonts;
            if (headerEnd > prefix.length || headerEnd > fileSize) {
                throw new FontFormatException("Truncated collection: header of " + numFonts + " members does not fit");
            }
            long[] offsets = new long[(int) numFonts];
            Set<Long> seen = new HashSet<>();
            for (int i = 0; i < offsets.length; i++) {
                long offset = reader.u32();
                if (offset < headerEnd || offset > fileSize - 12) {
                    throw new FontFormatException("Collection member " + i + " at " + offset
                            + " lies outside the file (" + fileSize + " bytes) or inside the header");
                }
                if (!seen.add(offset)) {
                    throw new FontFormatException("Collection members share offset " + offset);
                }
                offsets[i] = offset;
            }
            return new Header((int) major, (int) minor, offsets);
        }

        public int majorVersion() {
            return majorVersion;
        }

        public int minorVersion() {
            return minorVersion;
        }

        public int memberCount() {
            return memberOffsets.length;
        }

        public long memberOffset(int index) {
            return memberOffsets[index];
        }
    }

    private final byte[] data;
    private final Header header;

    private TrueTypeCollection(byte[] data, Header header) {
        this.data = data;
        this.header = header;
    }

    /** Parses the header of a whole collection held in memory. */
    public static TrueTypeCollection parse(byte[] data) {
        if (data.length > SfntFont.MAX_FONT_BYTES) {
            throw new FontFormatException(
                    "Collection of " + data.length + " bytes exceeds the " + SfntFont.MAX_FONT_BYTES + " limit");
        }
        byte[] prefix = data.length <= MAX_HEADER_BYTES ? data : Arrays.copyOf(data, MAX_HEADER_BYTES);
        return new TrueTypeCollection(data, Header.parse(prefix, data.length));
    }

    public Header header() {
        return header;
    }

    /** The SFNT directory of one member. */
    public SfntFont member(int index) {
        return SfntFont.parseAt(data, header.memberOffset(index));
    }

    /** The member's PostScript name, or empty when it has no name table. */
    public String postScriptName(int index) {
        SfntFont member = member(index);
        return member.hasTable("name") ? NameTable.parse(member.table("name")).postScriptName() : "";
    }

    /** Index of the member with that PostScript name; -1 when none. Members that cannot be read are skipped. */
    public int indexOf(String postScriptName) {
        for (int i = 0; i < header.memberCount(); i++) {
            try {
                if (postScriptName.equals(postScriptName(i))) {
                    return i;
                }
            } catch (FontFormatException unreadable) {
                // Another member may still match.
            }
        }
        return -1;
    }

    /** Whether the member's Unicode cmap maps every code point of {@code text}; false without a usable cmap. */
    public boolean supportsText(int index, String text) {
        SfntFont member = member(index);
        if (!member.hasTable("cmap")) {
            return false;
        }
        CmapTable.Subtable cmap = CmapTable.parse(member.table("cmap")).unicode();
        return text.codePoints().allMatch(codePoint -> cmap.glyphId(codePoint) != 0);
    }

    /**
     * Index of the member named {@code member}: a PostScript name, or {@code #index} for a member without one (as the
     * collection scanner names them); -1 when there is none.
     */
    public int memberIndex(String member) {
        if (member.startsWith("#")) {
            try {
                int index = Integer.parseInt(member.substring(1));
                return index >= 0 && index < header.memberCount() ? index : -1;
            } catch (NumberFormatException notAnIndex) {
                return -1;
            }
        }
        return indexOf(member);
    }

    /**
     * The member as a standalone TrueType font: its offset table and table directory followed by a copy of each table,
     * 4-byte aligned, with the offsets rewritten. Tables shared with other members are copied, so the result loads and
     * embeds like any {@code .ttf}. Members with CFF outlines raise {@link UnsupportedFontFormatException}.
     */
    public byte[] extract(int index) {
        SfntFont member = member(index);
        var tables = new java.util.ArrayList<>(member.directory().tables());
        tables.sort(java.util.Comparator.comparing(SfntTableRecord::tag));
        int count = tables.size();
        long size = 12L + 16L * count;
        for (SfntTableRecord table : tables) {
            size += (table.length() + 3) & ~3L;
        }
        if (size > SfntFont.MAX_FONT_BYTES) {
            throw new FontFormatException("Collection member of " + size + " bytes exceeds the "
                    + SfntFont.MAX_FONT_BYTES + " limit");
        }
        java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate((int) size);
        int searchRange = Integer.highestOneBit(count) * 16;
        out.putInt((int) member.directory().scalerType())
                .putShort((short) count)
                .putShort((short) searchRange)
                .putShort((short) (31 - Integer.numberOfLeadingZeros(Integer.highestOneBit(count))))
                .putShort((short) (count * 16 - searchRange));
        long offset = 12L + 16L * count;
        for (SfntTableRecord table : tables) {
            out.put(table.tag().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))
                    .putInt((int) table.checksum())
                    .putInt((int) offset)
                    .putInt((int) table.length());
            offset += (table.length() + 3) & ~3L;
        }
        for (SfntTableRecord table : tables) {
            out.put(data, (int) table.offset(), (int) table.length());
            out.position((out.position() + 3) & ~3);
        }
        return out.array();
    }
}
