package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdf.backend.PdfDocumentHandle;

import java.io.Closeable;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Font metrics and embedded resources for one output document (DOCX, XLSX or PPTX).
 *
 * <p>Families are resolved through a {@link FontLibrary}; each face is
 * embedded (subsetted) the first time text uses it. Families replaced by the
 * nearest available family are recorded so renderers can warn.</p>
 *
 * <p>Characters the fonts cannot encode are replaced with '?' and recorded,
 * so one unsupported character does not fail the whole render and the
 * replacement is reported as a warning.</p>
 *
 * <p>Faces are parsed once in FontProgram. A member of a TrueType collection (Cambria in cambria.ttc, the Chinese,
 * Japanese and Korean system fonts) is extracted there as a standalone TTF and embedded like any other face.</p>
 */
final class RenderFontKit implements Closeable {

    private final PdfDocumentHandle document;
    private final FontLibrary library;
    private final Map<FontProgram, RenderFontResource> embedded = new HashMap<>();
    private final Map<String, String> substitutions =
            new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<Integer> missingGlyphs = new TreeSet<>();
    private final Map<java.nio.ByteBuffer, RenderFontResource> resources = new HashMap<>();
    private RenderFontResource glyphFallback;
    private boolean glyphFallbackLoaded;

    private RenderFontKit(
            PdfDocumentHandle document,
            FontLibrary library
    ) {
        this.document = document;
        this.library = library;
    }

    static RenderFontKit load(
            PdfDocumentHandle document,
            FontLibrary library
    ) {
        RenderFontKit kit = new RenderFontKit(document, library);
        kit.regular();
        return kit;
    }

    RenderFontResource regular() {
        return select(false, false);
    }

    /** A face of the default family. */
    RenderFontResource select(
            boolean boldFace,
            boolean italicFace
    ) {
        return embed(library.defaults().face(boldFace, italicFace), null);
    }

    /** A face of the requested family, or of the nearest available one. */
    RenderFontResource select(
            String family,
            boolean boldFace,
            boolean italicFace
    ) {
        var legacy = vn.fisca.font.vietnamese.VietnameseLegacyFont.detect(family);

        if (legacy.isPresent()) {
            // A pre-Unicode Vietnamese font: its text is decoded by the caller and drawn in the Unicode family.
            FontLibrary.Resolution unicode = library.resolve(legacy.get().unicodeFamily());
            substitutions.putIfAbsent(family.trim(), unicode.family());

            return embed(unicode.faces().face(boldFace, italicFace), family);
        }

        FontLibrary.Resolution resolution = library.resolve(family);

        if (resolution.substituted()) {
            substitutions.putIfAbsent(
                    resolution.requested().trim(),
                    resolution.family()
            );
        }

        return embed(
                resolution.faces().face(boldFace, italicFace),
                resolution.source() == FontLibrary.Source.DEFAULT
                        ? null
                        : resolution.requested()
        );
    }

    /** See {@link FontLibrary#available(String)}. */
    boolean available(String family) {
        return library.available(family);
    }

    private RenderFontResource embed(
            FontProgram face,
            String requested
    ) {
        RenderFontResource font = embedded.get(face);

        if (font != null) {
            return font;
        }

        try {
            font = embedWithoutSubstitutions(face);
        } catch (RuntimeException unusable) {
            FontProgram fallback = library.defaults()
                    .face(face.bold(), face.italic());

            if (fallback == face) {
                throw new IllegalStateException(
                        "Default font cannot be embedded: " + face,
                        unusable
                );
            }

            if (requested != null) {
                substitutions.put(
                        requested.trim(),
                        FontLibrary.DEFAULT_FAMILY
                );
            }

            font = embed(fallback, null);
        }

        embedded.put(face, font);
        return font;
    }

    private RenderFontResource embedWithoutSubstitutions(FontProgram source) {
        return resources.computeIfAbsent(java.nio.ByteBuffer.wrap(source.bytes()), ignored ->
                new RenderFontResource(source.face(), document.embedDocumentFont(source.bytes())));
    }

    /**
     * Whether {@code codePoint} has no glyph in {@code font} but does in the
     * {@linkplain #glyphFallback() glyph fallback}, so it should be drawn
     * with the fallback instead of being replaced.
     */
    boolean needsGlyphFallback(
            int codePoint,
            RenderFontResource font
    ) {
        if (hasGlyph(font, codePoint)) {
            return false;
        }

        RenderFontResource fallback = glyphFallback();

        return fallback != null && hasGlyph(fallback, codePoint);
    }

    /**
     * The font for characters a text font lacks, such as ☐ or →, or null
     * when the library has none (see {@link FontLibrary#glyphFallback()}).
     * Embedded on first use.
     */
    RenderFontResource glyphFallback() {
        if (!glyphFallbackLoaded) {
            glyphFallbackLoaded = true;
            FontProgram face = library.glyphFallback();
            glyphFallback = face == null ? null : embed(face, null);
        }

        return glyphFallback;
    }

    /**
     * Replaces characters the font cannot encode with '?' and records them.
     */
    String printable(
            String value,
            RenderFontResource font
    ) {
        StringBuilder result = null;

        for (int offset = 0; offset < value.length(); ) {
            int codePoint = value.codePointAt(offset);
            int next = offset + Character.charCount(codePoint);

            if (!hasGlyph(font, codePoint)) {
                if (result == null) {
                    result = new StringBuilder(value.length());
                    result.append(value, 0, offset);
                }

                missingGlyphs.add(codePoint);
                result.append('?');
            } else if (result != null) {
                result.appendCodePoint(codePoint);
            }

            offset = next;
        }

        return result == null
                ? value
                : result.toString();
    }

    /**
     * Tests coverage without recording missing characters, for decorative
     * text such as bullets that has its own fallback.
     */
    boolean canEncode(
            String value,
            RenderFontResource font
    ) {
        return value.codePoints()
                .allMatch(codePoint -> hasGlyph(font, codePoint));
    }

    private boolean hasGlyph(
            RenderFontResource font,
            int codePoint
    ) {
        if (codePoint == '\t') {
            return true;
        }

        return font.face().supportsCodePoint(codePoint);
    }

    /**
     * Normalizes no-break spaces, removes control characters other than tab,
     * which PDF text operators cannot show, and composes the text to NFC.
     *
     * <p>Vietnamese text saved by some editors is decomposed (NFD): ộ is
     * stored as a base letter plus two marks. Drawn that way the marks land
     * on top of each other, and a reader extracting the PDF gets the
     * decomposed form, so a search for a composed placeholder finds nothing.
     * Composing here covers every renderer: this is the one gate all text
     * passes before it is measured and shown.</p>
     */
    static String sanitize(String value) {
        String text = value
                .replace(' ', ' ')
                .replaceAll(
                        "[\\p{Cc}&&[^\\t]]",
                        ""
                );

        return Normalizer.isNormalized(text, Normalizer.Form.NFC)
                ? text
                : Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    /**
     * Returns the replacement warning, or null when every character had a
     * glyph.
     *
     * @param code warning code
     * @param sourceLabel human-readable input kind, such as "DOCX text"
     */
    RenderWarning missingGlyphWarning(
            String code,
            String sourceLabel
    ) {
        if (missingGlyphs.isEmpty()) {
            return null;
        }

        StringBuilder codePoints = new StringBuilder();

        for (int codePoint : missingGlyphs) {
            if (!codePoints.isEmpty()) {
                codePoints.append(", ");
            }

            codePoints.append(String.format(
                    "U+%04X",
                    codePoint
            ));
        }

        return new RenderWarning(
                code,
                sourceLabel
                        + " contains "
                        + missingGlyphs.size()
                        + " character(s) without a glyph in the "
                        + "embedded fonts ("
                        + codePoints
                        + "); they are rendered as '?'"
        );
    }

    /**
     * Returns the substitution warnings: one with {@code metricCompatibleCode}
     * for families drawn with a metric-compatible substitute (Times New Roman
     * -> Liberation Serif keeps widths, line breaks and positions), one with
     * {@code code} for families replaced by a family with other metrics.
     * Empty when every requested family was found.
     *
     * @param code warning code for real substitutions
     * @param metricCompatibleCode warning code for metric-compatible substitutions
     * @param sourceLabel human-readable input kind, such as "DOCX text"
     */
    List<RenderWarning> fontSubstitutionWarnings(
            String code,
            String metricCompatibleCode,
            String sourceLabel
    ) {
        Map<String, String> metricCompatible = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, String> replaced = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        substitutions.forEach((requested, used) ->
                (FontLibrary.metricCompatible(requested, used) ? metricCompatible : replaced)
                        .put(requested, used));

        List<RenderWarning> warnings = new ArrayList<>(2);

        if (!metricCompatible.isEmpty()) {
            warnings.add(new RenderWarning(
                    metricCompatibleCode,
                    sourceLabel
                            + " draws "
                            + metricCompatible.size()
                            + " font family(ies) with a metric-compatible "
                            + "substitute, so text keeps its widths and "
                            + "positions ("
                            + pairs(metricCompatible)
                            + ")"
            ));
        }

        if (!replaced.isEmpty()) {
            warnings.add(new RenderWarning(
                    code,
                    sourceLabel
                            + " uses "
                            + replaced.size()
                            + " font family(ies) not found in "
                            + library.searchedSources()
                            + "; the nearest available family is drawn "
                            + "instead ("
                            + pairs(replaced)
                            + ")"
            ));
        }

        return warnings;
    }

    private static String pairs(Map<String, String> substitutions) {
        StringBuilder pairs = new StringBuilder();

        substitutions.forEach((requested, used) -> {
            if (!pairs.isEmpty()) {
                pairs.append(", ");
            }

            pairs.append(requested).append(" -> ").append(used);
        });

        return pairs.toString();
    }

    @Override
    public void close() { resources.clear(); embedded.clear(); }
}
