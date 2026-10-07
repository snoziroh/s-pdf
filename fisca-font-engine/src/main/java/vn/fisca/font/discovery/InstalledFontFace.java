package vn.fisca.font.discovery;

/**
 * One indexable face of an installed font file. {@code collectionName} is the member's PostScript name inside a
 * TrueType collection (or {@code #index} when the member has none) and null for a standalone font.
 */
public record InstalledFontFace(String family, boolean bold, boolean italic, int weight, int widthClass,
                                String collectionName) {

    /**
     * Whether the font engine can measure and embed this face. A collection member is discoverable (its family and
     * style are known, so a request for it is recognised) but not renderable.
     */
    public boolean renderable() {
        return collectionName == null;
    }
}
