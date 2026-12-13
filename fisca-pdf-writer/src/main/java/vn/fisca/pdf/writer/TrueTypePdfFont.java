package vn.fisca.pdf.writer;

import vn.fisca.font.CffFontFace;
import vn.fisca.font.FontFace;
import vn.fisca.font.cff.CffSubsetter;
import vn.fisca.font.FontFaces;
import vn.fisca.font.subset.TrueTypeSubsetResult;
import vn.fisca.font.subset.TrueTypeSubsetter;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A TrueType font embedded as a subset Type0 / CIDFontType2 font under Identity-H. Text is encoded to CIDs as it is
 * used; the PDF objects are built every time the document is written, from the CIDs assigned by then:
 *
 * <pre>
 * Type0 (Identity-H, ToUnicode) -> CIDFontType2 (W, DW, CIDToGIDMap) -> FontDescriptor -> FontFile2 (subset TTF)
 * </pre>
 *
 * The subset is made at write time, once the whole document's glyph usage is known: the glyphs behind the assigned
 * CIDs plus their composite dependencies, renumbered. CIDs and ToUnicode are unaffected; CIDToGIDMap maps each CID to
 * the glyph's NEW id. Widths come from the original font's hmtx (advances are unchanged), scaled to 1000 units per
 * em. BaseFont and FontName carry the deterministic subset prefix, e.g. {@code ABCDEF+LiberationSans}.
 *
 * <p>An OpenType font with CFF outlines ({@code .otf}) is embedded the same way but as a CIDFontType0 with a
 * CID-keyed CFF subset in FontFile3 /CIDFontType0C. The subset's glyph {@code i} is CID {@code i}, so it needs no
 * CIDToGIDMap.</p>
 */
public final class TrueTypePdfFont {

    /** Keeps tag + '+' + name within the 63-character PostScript name limit. */
    private static final int MAX_NAME_LENGTH = 50;

    private final FontFace face;
    private final TrueTypeSubsetter subsetter;
    private final String pdfName;
    private final CidAssignment cids;

    private TrueTypePdfFont(FontFace face, TrueTypeSubsetter subsetter, String pdfName) {
        this.face = face;
        this.subsetter = subsetter;
        this.pdfName = pdfName;
        this.cids = new CidAssignment(face, pdfName);
    }

    /**
     * @throws vn.fisca.font.FontFormatException if the data is not a usable TrueType font (size and structure limits
     *                                           are those of the font engine)
     */
    private boolean typographicBounds;
    void useTypographicBounds() { typographicBounds = true; }

    public static TrueTypePdfFont create(byte[] fontData) {
        byte[] copy = fontData.clone();
        FontFace face = FontFaces.load(copy);
        return new TrueTypePdfFont(face, face instanceof CffFontFace ? null : TrueTypeSubsetter.of(copy),
                sanitizeName(face));
    }

    /**
     * The font's name without subset prefix: the PostScript name with anything but [A-Za-z0-9_.-] removed. The PDF's
     * BaseFont is this name behind a six-letter tag.
     */
    public String pdfName() {
        return pdfName;
    }

    /** Width of {@code text} at {@code fontSize}, in the same units as the size; fails with MissingGlyphException for unsupported characters. */
    public double textWidth(String text, double fontSize) {
        long units = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            cids.requireSupported(codePoint);
            units += face.glyphMetrics(face.glyphId(codePoint)).advanceWidth();
        }
        return units * fontSize / face.unitsPerEm();
    }

    /** Character codes for {@code text}; assigns CIDs on first use. Throws MissingGlyphException, assigning nothing. */
    public byte[] encode(String text) {
        return PdfTextEncoder.encode(text, cids);
    }

    FontFace face() {
        return face;
    }

    CidAssignment cids() {
        return cids;
    }

    /** Builds the Type0 dictionary and, through {@code sink}, everything it references. */
    public PdfObject build(PdfDocumentWriter.ObjectSink sink) {
        if (face instanceof CffFontFace cff) {
            return buildCff(sink, cff);
        }
        int unitsPerEm = face.unitsPerEm();
        int maxCid = cids.maxCid();

        // Glyphs behind every assigned CID; the code points go into the subset's own cmap.
        List<Integer> usedGlyphs = new ArrayList<>(maxCid + 1);
        Map<Integer, Integer> codePointToGlyph = new TreeMap<>();
        List<Integer> codePoints = cids.codePointsByCid();
        for (int cid = 0; cid <= maxCid; cid++) {
            usedGlyphs.add(cids.glyphId(cid));
            if (cid > 0) {
                codePointToGlyph.put(codePoints.get(cid), cids.glyphId(cid));
            }
        }
        TrueTypeSubsetResult subset = subsetter.subset(usedGlyphs, codePointToGlyph, pdfName);
        String subsetName = subset.postScriptName();
        byte[] data = subset.fontData();

        PdfIndirectReference fontFile = sink.addStream(
                PdfDictionary.builder().putInt("Length1", data.length).build(), data);

        FontDescriptorValues d = FontDescriptorValues.of(face);
        PdfIndirectReference descriptor = sink.add(PdfDictionary.builder()
                .putName("Type", "FontDescriptor")
                .putName("FontName", subsetName)
                .putInt("Flags", d.flags())
                .put("FontBBox", PdfArray.ofNumbers(d.xMin(), typographicBounds ? d.descent() : d.yMin(), d.xMax(), typographicBounds ? d.capHeight() : d.yMax()))
                .put("ItalicAngle", PdfNumber.of(d.italicAngle()))
                .putInt("Ascent", d.ascent())
                .putInt("Descent", d.descent())
                .putInt("CapHeight", d.capHeight())
                .putInt("StemV", d.stemV())
                .put("FontFile2", fontFile)
                .build());

        byte[] cidToGid = new byte[Math.multiplyExact(maxCid + 1, 2)];
        List<PdfObject> widths = new ArrayList<>(maxCid + 1);
        for (int cid = 0; cid <= maxCid; cid++) {
            int glyph = cids.glyphId(cid);
            if (glyph < 0 || glyph > 0xFFFF) {
                throw new IllegalStateException("Glyph id " + glyph + " for CID " + cid + " is out of range");
            }
            int subsetGlyph = subset.newGlyphId(glyph);
            cidToGid[2 * cid] = (byte) (subsetGlyph >> 8);
            cidToGid[2 * cid + 1] = (byte) subsetGlyph;
            widths.add(PdfNumber.of(FontDescriptorValues.scale(face.glyphMetrics(glyph).advanceWidth(), unitsPerEm)));
        }
        PdfIndirectReference cidToGidMap = sink.addStream(PdfDictionary.empty(), cidToGid);

        // DW is the .notdef advance; /W lists every assigned CID explicitly, so DW is only a fallback.
        int defaultWidth = FontDescriptorValues.scale(face.glyphMetrics(0).advanceWidth(), unitsPerEm);
        PdfIndirectReference cidFont = sink.add(PdfDictionary.builder()
                .putName("Type", "Font")
                .putName("Subtype", "CIDFontType2")
                .putName("BaseFont", subsetName)
                .put("CIDSystemInfo", PdfDictionary.builder()
                        .put("Registry", PdfString.ofLatin1("Adobe"))
                        .put("Ordering", PdfString.ofLatin1("Identity"))
                        .putInt("Supplement", 0)
                        .build())
                .put("FontDescriptor", descriptor)
                .putInt("DW", defaultWidth)
                .put("W", PdfArray.of(PdfNumber.of(0), new PdfArray(widths)))
                .put("CIDToGIDMap", cidToGidMap)
                .build());

        return type0(sink, subsetName, cidFont);
    }

    /** CFF outlines: CIDFontType0 over a CID-keyed CFF subset whose glyph i is CID i. */
    private PdfObject buildCff(PdfDocumentWriter.ObjectSink sink, CffFontFace cff) {
        int unitsPerEm = face.unitsPerEm();
        int maxCid = cids.maxCid();
        List<Integer> glyphsByCid = new ArrayList<>(maxCid + 1);
        List<PdfObject> widths = new ArrayList<>(maxCid + 1);
        for (int cid = 0; cid <= maxCid; cid++) {
            int glyph = cids.glyphId(cid);
            glyphsByCid.add(glyph);
            widths.add(PdfNumber.of(FontDescriptorValues.scale(face.glyphMetrics(glyph).advanceWidth(), unitsPerEm)));
        }
        String subsetName = cffSubsetTag(glyphsByCid) + "+" + pdfName;
        byte[] data = CffSubsetter.subset(cff.cff(), glyphsByCid, subsetName);
        PdfIndirectReference fontFile = sink.addStream(
                PdfDictionary.builder().putName("Subtype", "CIDFontType0C").build(), data);

        FontDescriptorValues d = FontDescriptorValues.of(face);
        PdfIndirectReference descriptor = sink.add(PdfDictionary.builder()
                .putName("Type", "FontDescriptor")
                .putName("FontName", subsetName)
                .putInt("Flags", d.flags())
                .put("FontBBox", PdfArray.ofNumbers(d.xMin(), typographicBounds ? d.descent() : d.yMin(), d.xMax(), typographicBounds ? d.capHeight() : d.yMax()))
                .put("ItalicAngle", PdfNumber.of(d.italicAngle()))
                .putInt("Ascent", d.ascent())
                .putInt("Descent", d.descent())
                .putInt("CapHeight", d.capHeight())
                .putInt("StemV", d.stemV())
                .put("FontFile3", fontFile)
                .build());

        int defaultWidth = FontDescriptorValues.scale(face.glyphMetrics(0).advanceWidth(), unitsPerEm);
        PdfIndirectReference cidFont = sink.add(PdfDictionary.builder()
                .putName("Type", "Font")
                .putName("Subtype", "CIDFontType0")
                .putName("BaseFont", subsetName)
                .put("CIDSystemInfo", PdfDictionary.builder()
                        .put("Registry", PdfString.ofLatin1("Adobe"))
                        .put("Ordering", PdfString.ofLatin1("Identity"))
                        .putInt("Supplement", 0)
                        .build())
                .put("FontDescriptor", descriptor)
                .putInt("DW", defaultWidth)
                .put("W", PdfArray.of(PdfNumber.of(0), new PdfArray(widths)))
                .build());
        return type0(sink, subsetName, cidFont);
    }

    private PdfObject type0(PdfDocumentWriter.ObjectSink sink, String subsetName, PdfIndirectReference cidFont) {
        PdfIndirectReference toUnicode = sink.addStream(PdfDictionary.empty(),
                ToUnicodeCMap.build(cids.codePointsByCid()));

        return PdfDictionary.builder()
                .putName("Type", "Font")
                .putName("Subtype", "Type0")
                .putName("BaseFont", subsetName)
                .putName("Encoding", "Identity-H")
                .put("DescendantFonts", PdfArray.of(cidFont))
                .put("ToUnicode", toUnicode)
                .build();
    }

    /** Six letters A-Z from SHA-256 over the font name and the glyphs by CID: same input, same tag. */
    private String cffSubsetTag(List<Integer> glyphsByCid) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            digest.update(pdfName.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            for (int glyph : glyphsByCid) {
                digest.update(new byte[] {(byte) (glyph >> 8), (byte) glyph});
            }
            byte[] hash = digest.digest();
            StringBuilder tag = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                tag.append((char) ('A' + (hash[i] & 0xFF) % 26));
            }
            return tag.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }

    private static String sanitizeName(FontFace face) {
        String raw = face.names().postScriptName();
        if (raw.isBlank()) {
            raw = face.names().fullName();
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9_.-]", "");
        if (cleaned.length() > MAX_NAME_LENGTH) {
            cleaned = cleaned.substring(0, MAX_NAME_LENGTH);
        }
        return cleaned.isEmpty() ? "EmbeddedFont" : cleaned;
    }
}
