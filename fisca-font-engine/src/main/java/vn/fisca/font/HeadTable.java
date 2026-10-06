package vn.fisca.font;

/** The 'head' table. {@code unitsPerEm} must lie in 16..16384 (OpenType spec); the magic number is checked. */
public record HeadTable(int flags, int unitsPerEm, long created, long modified,
                        int xMin, int yMin, int xMax, int yMax, int macStyle, int indexToLocFormat) {

    public static final int MIN_UNITS_PER_EM = 16;
    public static final int MAX_UNITS_PER_EM = 16_384;
    private static final long MAGIC = 0x5F0F3CF5L;
    private static final int LENGTH = 54;

    static HeadTable parse(FontDataReader table) {
        if (table.length() < LENGTH) {
            throw new FontFormatException("'head' table is " + table.length() + " bytes; at least " + LENGTH + " needed");
        }
        table.skip(12); // version, fontRevision, checkSumAdjustment
        if (table.u32() != MAGIC) {
            throw new FontFormatException("'head' magic number is wrong");
        }
        int flags = table.u16();
        int unitsPerEm = table.u16();
        if (unitsPerEm < MIN_UNITS_PER_EM || unitsPerEm > MAX_UNITS_PER_EM) {
            throw new FontFormatException("unitsPerEm " + unitsPerEm + " outside "
                    + MIN_UNITS_PER_EM + ".." + MAX_UNITS_PER_EM);
        }
        long created = table.longDateTime();
        long modified = table.longDateTime();
        int xMin = table.fword();
        int yMin = table.fword();
        int xMax = table.fword();
        int yMax = table.fword();
        int macStyle = table.u16();
        table.skip(4); // lowestRecPPEM, fontDirectionHint
        int indexToLocFormat = table.i16();
        if (indexToLocFormat != 0 && indexToLocFormat != 1) {
            throw new FontFormatException("indexToLocFormat " + indexToLocFormat + " is neither 0 nor 1");
        }
        return new HeadTable(flags, unitsPerEm, created, modified, xMin, yMin, xMax, yMax, macStyle,
                indexToLocFormat);
    }
}
