package vn.fisca.pdf.writer;

import vn.fisca.font.FontFace;
import vn.fisca.pdf.backend.MissingGlyphException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Assigns character ids (CIDs) to the Unicode code points used with one embedded font, in first-use order: CID 0 is
 * .notdef, then 1, 2, 3, ... Every distinct code point gets its own CID even when several map to one glyph, so
 * ToUnicode can return exactly what was typed. The same code point always keeps its CID within the document. CIDs are
 * two-byte codes under Identity-H, hence the limit of {@value #MAX_CID}.
 */
final class CidAssignment {

    static final int MAX_CID = 0xFFFF;

    private final FontFace face;
    private final String fontName;
    private final Map<Integer, Integer> codePointToCid = new HashMap<>();
    /** Index = CID. Entry 0 is .notdef, which has no Unicode value. */
    private final List<Integer> glyphIds = new ArrayList<>(List.of(0));
    private final List<Integer> codePoints = new ArrayList<>(List.of(-1));

    CidAssignment(FontFace face, String fontName) {
        this.face = face;
        this.fontName = fontName;
    }

    /** CID of the code point, assigning the next free one on first use. */
    int cidFor(int codePoint) {
        Integer existing = codePointToCid.get(codePoint);
        if (existing != null) {
            return existing;
        }
        requireSupported(codePoint);
        if (glyphIds.size() > MAX_CID) {
            throw new IllegalStateException("More than " + MAX_CID + " distinct characters used with font " + fontName);
        }
        int glyph = face.glyphId(codePoint);
        if (glyph < 1 || glyph > 0xFFFF) {
            throw new IllegalStateException("Glyph id " + glyph + " of U+%04X cannot be stored in a CIDToGIDMap"
                    .formatted(codePoint));
        }
        int cid = glyphIds.size();
        glyphIds.add(glyph);
        codePoints.add(codePoint);
        codePointToCid.put(codePoint, cid);
        return cid;
    }

    /** Fails with {@link MissingGlyphException} unless the font draws {@code codePoint}; assigns nothing. */
    void requireSupported(int codePoint) {
        if (!face.supportsCodePoint(codePoint)) {
            throw new MissingGlyphException(codePoint, fontName);
        }
    }

    /** Highest CID assigned so far (0 when only .notdef exists). */
    int maxCid() {
        return glyphIds.size() - 1;
    }

    int glyphId(int cid) {
        return glyphIds.get(cid);
    }

    /** Code points indexed by CID; entry 0 is -1. */
    List<Integer> codePointsByCid() {
        return List.copyOf(codePoints);
    }
}
