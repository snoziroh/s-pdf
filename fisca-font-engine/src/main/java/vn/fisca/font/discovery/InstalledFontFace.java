package vn.fisca.font.discovery;

/**
 * One indexable face of an installed font file. {@code collectionName} is the member's PostScript name inside a
 * TrueType collection and null for a standalone font.
 */
public record InstalledFontFace(String family, boolean bold, boolean italic, int weight, int widthClass,
                                String collectionName) {
}
