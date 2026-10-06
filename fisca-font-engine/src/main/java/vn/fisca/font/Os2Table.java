package vn.fisca.font;

/**
 * The 'OS/2' table fields layout and PDF font descriptors need. Fields the table is too short to hold are 0 and
 * reported by {@link #hasMetrics()}; nothing is read past the table's end.
 *
 * @param hasMetrics true when typo and win metrics were present (table length >= 78)
 */
public record Os2Table(int version, int weightClass, int widthClass, int fsSelection,
                       int typoAscender, int typoDescender, int typoLineGap, int winAscent, int winDescent,
                       boolean hasMetrics) {

    static Os2Table parse(FontDataReader table) {
        if (table.length() < 8) {
            throw new FontFormatException("'OS/2' table is " + table.length() + " bytes; at least 8 needed");
        }
        int version = table.u16At(0);
        int weight = table.u16At(4);
        int width = table.u16At(6);
        int selection = table.length() >= 64 ? table.u16At(62) : 0;
        if (table.length() < 78) {
            return new Os2Table(version, weight, width, selection, 0, 0, 0, 0, 0, false);
        }
        return new Os2Table(version, weight, width, selection, table.i16At(68), table.i16At(70), table.i16At(72),
                table.u16At(74), table.u16At(76), true);
    }
}
