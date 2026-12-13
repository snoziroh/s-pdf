package vn.fisca.font.discovery;

/**
 * One indexable face of an installed font file. {@code collectionName} is the member's PostScript name inside a
 * TrueType collection (or {@code #index} when the member has none) and null for a standalone font.
 */
public record InstalledFontFace(String family, boolean bold, boolean italic, int weight, int widthClass,
                                String collectionName) {

    /**
     * Whether the face is a standalone file the font engine loads as is. A collection member is drawn after
     * {@link vn.fisca.font.TrueTypeCollection#extract extraction} as a standalone font.
     */
    public boolean renderable() {
        return collectionName == null;
    }
}
