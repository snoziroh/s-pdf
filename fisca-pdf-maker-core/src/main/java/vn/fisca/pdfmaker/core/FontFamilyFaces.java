package vn.fisca.pdfmaker.core;

/**
 * The regular, bold, italic and bold-italic faces available for one family.
 *
 * <p>A missing style uses the closest available face, as Word does when a
 * family ships without a matching style.</p>
 */
record FontFamilyFaces(
        FontProgram regular,
        FontProgram bold,
        FontProgram italic,
        FontProgram boldItalic
) {

    /** Returns null when no face is present. */
    static FontFamilyFaces of(
            FontProgram regular,
            FontProgram bold,
            FontProgram italic,
            FontProgram boldItalic
    ) {
        if (regular == null && bold == null && italic == null && boldItalic == null) {
            return null;
        }

        return new FontFamilyFaces(regular, bold, italic, boldItalic);
    }

    FontProgram face(boolean boldFace, boolean italicFace) {
        FontProgram[] preference;

        if (boldFace && italicFace) {
            preference = new FontProgram[] {boldItalic, bold, italic, regular};
        } else if (boldFace) {
            preference = new FontProgram[] {bold, regular, boldItalic, italic};
        } else if (italicFace) {
            preference = new FontProgram[] {italic, regular, boldItalic, bold};
        } else {
            preference = new FontProgram[] {regular, italic, bold, boldItalic};
        }

        for (FontProgram candidate : preference) {
            if (candidate != null) {
                return candidate;
            }
        }

        throw new IllegalStateException("font family has no faces");
    }
}
