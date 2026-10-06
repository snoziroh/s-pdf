package vn.fisca.font;

/** One entry of the SFNT table directory. {@code checksum} is stored but not verified: real fonts often get it wrong. */
public record SfntTableRecord(String tag, long checksum, long offset, long length) {
}
