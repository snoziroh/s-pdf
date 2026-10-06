package vn.fisca.font;

/**
 * The two 'post' header fields PDF font descriptors need. The table is optional and only informative, so a missing or
 * short table yields {@link #ABSENT} instead of an error.
 */
record PostTable(double italicAngle, boolean fixedPitch) {

    static final PostTable ABSENT = new PostTable(0, false);

    static PostTable parse(FontDataReader table) {
        if (table.length() < 16) {
            return ABSENT;
        }
        double angle = (int) table.u32At(4) / 65536.0;
        return new PostTable(angle, table.u32At(12) != 0);
    }
}
