package vn.fisca.font;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A parsed SFNT container: the table directory over the raw font bytes. Table contents are read on demand through
 * bounds-checked slices. Accepts scaler types 0x00010000 and {@code true}; {@code OTTO} (CFF) and {@code ttcf}
 * (collections) raise {@link UnsupportedFontFormatException}.
 */
public final class SfntFont {

    /** Largest font accepted, in bytes. Every table-sized allocation is bounded by this. */
    public static final int MAX_FONT_BYTES = 64 * 1024 * 1024;
    /** Largest table directory accepted. Real fonts have 10-30 tables. */
    public static final int MAX_TABLES = 512;

    private static final long TRUETYPE = 0x00010000L;
    private static final long TRUE = 0x74727565L;
    private static final long OTTO = 0x4F54544FL;
    private static final long TTCF = 0x74746366L;

    private final byte[] data;
    private final SfntDirectory directory;

    private SfntFont(byte[] data, SfntDirectory directory) {
        this.data = data;
        this.directory = directory;
    }

    public static SfntFont parse(byte[] data) {
        return parseAt(data, 0);
    }

    /**
     * Parses the SFNT whose offset table starts at {@code base}, as for a member of a TrueType collection. Table offsets
     * stay absolute within {@code data}.
     */
    static SfntFont parseAt(byte[] data, long base) {
        if (data.length > MAX_FONT_BYTES) {
            throw new FontFormatException("Font of " + data.length + " bytes exceeds the " + MAX_FONT_BYTES + " limit");
        }
        if (base < 0 || base > data.length - 12L) {
            throw new FontFormatException("Truncated font: " + data.length + " bytes is smaller than an SFNT header"
                    + (base == 0 ? "" : " at " + base));
        }
        FontDataReader reader = FontDataReader.of(data);
        reader.seek(base);
        long scaler = reader.u32();
        if (scaler == OTTO) {
            throw new UnsupportedFontFormatException("OpenType font with CFF outlines (OTTO) is not supported");
        }
        if (scaler == TTCF) {
            throw new UnsupportedFontFormatException("TrueType collections (ttcf) are not supported");
        }
        if (scaler != TRUETYPE && scaler != TRUE) {
            throw new FontFormatException("Unknown SFNT scaler type 0x" + Long.toHexString(scaler));
        }
        int numTables = reader.u16();
        reader.skip(6); // searchRange, entrySelector, rangeShift: redundant, not trusted
        if (numTables == 0 || numTables > MAX_TABLES) {
            throw new FontFormatException("Table count " + numTables + " outside 1.." + MAX_TABLES);
        }
        if ((long) numTables * 16 > reader.remaining()) {
            throw new FontFormatException("Truncated font: table directory of " + numTables + " entries does not fit");
        }
        long directoryEnd = base + 12L + 16L * numTables;
        List<SfntTableRecord> tables = new ArrayList<>(numTables);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < numTables; i++) {
            String tag = reader.tag();
            long checksum = reader.u32();
            long offset = reader.u32();
            long length = reader.u32();
            if (!seen.add(tag)) {
                throw new FontFormatException("Duplicate table '" + tag + "'");
            }
            if (offset < directoryEnd || offset + length > data.length) {
                throw new FontFormatException("Table '" + tag + "' at " + offset + "+" + length
                        + " lies outside the font (" + data.length + " bytes) or inside the directory");
            }
            tables.add(new SfntTableRecord(tag, checksum, offset, length));
        }
        return new SfntFont(data, new SfntDirectory(scaler, tables));
    }

    public SfntDirectory directory() {
        return directory;
    }

    public boolean hasTable(String tag) {
        return directory.find(tag).isPresent();
    }

    /** A reader over just that table's bytes. */
    public FontDataReader table(String tag) {
        SfntTableRecord record = directory.find(tag)
                .orElseThrow(() -> new FontFormatException("Missing required table '" + tag + "'"));
        return FontDataReader.of(data).slice(record.offset(), record.length());
    }
}
