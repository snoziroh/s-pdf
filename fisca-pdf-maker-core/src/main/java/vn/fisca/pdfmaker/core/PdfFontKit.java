package vn.fisca.pdfmaker.core;

import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Fonts embedded into one output PDF through PDFBox directly.
 *
 * <p>Legacy: DOCX and XLSX moved to {@link RenderFontKit}, which sits behind the PDF backend abstraction. Only the
 * PPTX renderer still draws through PDFBox and therefore still uses this kit.</p>
 *
 * <p>Families are resolved through a {@link FontLibrary}; each face is
 * embedded (subsetted) the first time text uses it. Families replaced by the
 * nearest available family are recorded so renderers can warn.</p>
 *
 * <p>Characters the fonts cannot encode are replaced with '?' and recorded,
 * so one unsupported character does not fail the whole render and the
 * replacement is reported as a warning.</p>
 *
 * <p>Close the kit only after the document is saved: faces taken from
 * TrueType collections are read while subsetting.</p>
 */
final class PdfFontKit implements Closeable {

    private final PDDocument document;
    private final FontLibrary library;
    private final Map<FontProgram, PDType0Font> embedded = new HashMap<>();
    private final Map<String, String> substitutions =
            new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final List<Closeable> openCollections = new ArrayList<>();
    private final Set<Integer> missingGlyphs = new TreeSet<>();
    private final Map<PDType0Font, Map<Integer, Boolean>> glyphCoverage =
            new HashMap<>();
    private PDType0Font glyphFallback;
    private boolean glyphFallbackLoaded;

    private PdfFontKit(
            PDDocument document,
            FontLibrary library
    ) {
        this.document = document;
        this.library = library;
    }

    static PdfFontKit load(
            PDDocument document,
            FontLibrary library
    ) {
        PdfFontKit kit = new PdfFontKit(document, library);
        kit.regular();
        return kit;
    }

    PDType0Font regular() {
        return select(false, false);
    }

    /** A face of the default family. */
    PDType0Font select(
            boolean boldFace,
            boolean italicFace
    ) {
        return embed(library.defaults().face(boldFace, italicFace), null);
    }

    /** A face of the requested family, or of the nearest available one. */
    PDType0Font select(
            String family,
            boolean boldFace,
            boolean italicFace
    ) {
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

    private PDType0Font embed(
            FontProgram face,
            String requested
    ) {
        PDType0Font font = embedded.get(face);

        if (font != null) {
            return font;
        }

        try {
            font = face.collectionFontName() == null
                    ? embedWithoutSubstitutions(face)
                    : embedCollectionMember(face);
        } catch (IOException | RuntimeException unusable) {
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

        useWordsTypographicBoundingBox(font);
        embedded.put(face, font);
        return font;
    }

    /**
     * Narrows the embedded font descriptor's bounding box to the band Word
     * writes for the same face: from the descender up to the cap height.
     *
     * <p>PDFBox copies the bounding box out of the font program, which spans
     * every accent, swash and box-drawing glyph the face contains. Word
     * instead writes {@code [descent, capHeight]}: its Times New Roman Bold
     * descriptor reads -216..677 where the program's own box is roughly three
     * times as tall.</p>
     *
     * <p>The difference is not cosmetic. PDFBox reports a glyph's height as
     * {@code min(boundingBoxHeight / 2, capHeight)}, which workflow-module
     * reads through {@code TextPosition.getHeightDir()} to place a signature
     * slot at the top of a placeholder box. Keeping the program's box made
     * every box about 2.5pt taller than Word's at 12pt, and moved the top of
     * the slot by the same amount.</p>
     */
    private static void useWordsTypographicBoundingBox(PDType0Font font) {
        PDFontDescriptor descriptor = font.getFontDescriptor();

        if (descriptor == null) {
            return;
        }

        PDRectangle box = descriptor.getFontBoundingBox();
        float capHeight = descriptor.getCapHeight();
        float descent = descriptor.getDescent();

        if (box == null || capHeight <= 0.0f || descent >= 0.0f) {
            return;
        }

        descriptor.setFontBoundingBox(new PDRectangle(
                box.getLowerLeftX(),
                descent,
                box.getWidth(),
                capHeight - descent
        ));
    }

    /**
     * Embeds a font with glyph substitution off. PDFBox otherwise applies the
     * font's ccmp, liga and clig features in showText, which Word does not:
     * Carlito (for Calibri) turns "ti" into one ligature glyph that text
     * extraction reads as nothing, so "creation" came out as "crea on" and a
     * placeholder containing "ti" could not be found. Widths were already
     * measured glyph by glyph, without the ligature.
     */
    private PDType0Font embedWithoutSubstitutions(FontProgram face) throws IOException {
        TrueTypeFont program = new TTFParser().parse(new RandomAccessReadBuffer(face.bytes()));
        document.registerTrueTypeFontForClosing(program);
        program.setEnableGsub(false);
        return PDType0Font.load(document, program, true);
    }

    private PDType0Font embedCollectionMember(FontProgram face)
            throws IOException {
        TrueTypeCollection collection = new TrueTypeCollection(
                new ByteArrayInputStream(face.bytes())
        );
        openCollections.add(collection);
        TrueTypeFont member = collection.getFontByName(
                face.collectionFontName()
        );

        if (member == null) {
            throw new IOException(
                    "Font " + face.collectionFontName()
                            + " is missing from its collection"
            );
        }

        member.setEnableGsub(false);
        return PDType0Font.load(document, member, true);
    }

    /**
     * Whether {@code codePoint} has no glyph in {@code font} but does in the
     * {@linkplain #glyphFallback() glyph fallback}, so it should be drawn
     * with the fallback instead of being replaced.
     */
    boolean needsGlyphFallback(
            int codePoint,
            PDType0Font font
    ) {
        if (hasGlyph(font, codePoint)) {
            return false;
        }

        PDType0Font fallback = glyphFallback();

        return fallback != null && hasGlyph(fallback, codePoint);
    }

    /**
     * The font for characters a text font lacks, such as ☐ or →, or null
     * when the library has none (see {@link FontLibrary#glyphFallback()}).
     * Embedded on first use.
     */
    PDType0Font glyphFallback() {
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
            PDType0Font font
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
            PDType0Font font
    ) {
        return value.codePoints()
                .allMatch(codePoint -> hasGlyph(font, codePoint));
    }

    private boolean hasGlyph(
            PDType0Font font,
            int codePoint
    ) {
        if (codePoint == '\t') {
            return true;
        }

        return glyphCoverage
                .computeIfAbsent(font, ignored -> new HashMap<>())
                .computeIfAbsent(codePoint, value -> {
                    try {
                        font.encode(new String(
                                Character.toChars(value)
                        ));
                        return true;
                    } catch (IllegalArgumentException
                             | IOException missing) {
                        return false;
                    }
                });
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

    static float textWidth(
            PDType0Font font,
            float fontSize,
            String text
    ) throws IOException {
        return font.getStringWidth(text)
                / 1000.0f
                * fontSize;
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
    public void close() throws IOException {
        IOException failure = null;

        for (Closeable collection : openCollections) {
            try {
                collection.close();
            } catch (IOException exception) {
                failure = exception;
            }
        }

        openCollections.clear();

        if (failure != null) {
            throw failure;
        }
    }
}
