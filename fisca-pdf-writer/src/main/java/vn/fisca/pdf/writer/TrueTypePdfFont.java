package vn.fisca.pdf.writer;

import vn.fisca.font.FontFace;
import vn.fisca.font.FontFaces;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;

import java.util.ArrayList;
import java.util.List;

/**
 * A whole TrueType program embedded as a Type0 / CIDFontType2 font under Identity-H. Text is encoded to CIDs as it is
 * used; the PDF objects are built when the document is written, from the CIDs assigned by then:
 *
 * <pre>
 * Type0 (Identity-H, ToUnicode) -> CIDFontType2 (W, DW, CIDToGIDMap) -> FontDescriptor -> FontFile2 (original bytes)
 * </pre>
 *
 * Widths come from the font engine's hmtx values, scaled to 1000 units per em. No subsetting: the font is embedded
 * unchanged, so BaseFont carries no subset prefix.
 */
public final class TrueTypePdfFont {

    private final FontFace face;
    private final byte[] data;
    private final String pdfName;
    private final CidAssignment cids;

    private TrueTypePdfFont(FontFace face, byte[] data, String pdfName) {
        this.face = face;
        this.data = data;
        this.pdfName = pdfName;
        this.cids = new CidAssignment(face, pdfName);
    }

    /**
     * @throws vn.fisca.font.FontFormatException if the data is not a usable TrueType font (size and structure limits
     *                                           are those of the font engine)
     */
    public static TrueTypePdfFont create(byte[] fontData) {
        byte[] copy = fontData.clone();
        FontFace face = FontFaces.load(copy);
        return new TrueTypePdfFont(face, copy, sanitizeName(face));
    }

    /** The PDF name used for BaseFont and FontName: the PostScript name with anything but [A-Za-z0-9_.-] removed. */
    public String pdfName() {
        return pdfName;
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
    PdfObject build(PdfDocumentWriter.ObjectSink sink) {
        int unitsPerEm = face.unitsPerEm();
        int maxCid = cids.maxCid();

        PdfIndirectReference fontFile = sink.addStream(
                PdfDictionary.builder().putInt("Length1", data.length).build(), data);

        FontDescriptorValues d = FontDescriptorValues.of(face);
        PdfIndirectReference descriptor = sink.add(PdfDictionary.builder()
                .putName("Type", "FontDescriptor")
                .putName("FontName", pdfName)
                .putInt("Flags", d.flags())
                .put("FontBBox", PdfArray.ofNumbers(d.xMin(), d.yMin(), d.xMax(), d.yMax()))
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
            cidToGid[2 * cid] = (byte) (glyph >> 8);
            cidToGid[2 * cid + 1] = (byte) glyph;
            widths.add(PdfNumber.of(FontDescriptorValues.scale(face.glyphMetrics(glyph).advanceWidth(), unitsPerEm)));
        }
        PdfIndirectReference cidToGidMap = sink.addStream(PdfDictionary.empty(), cidToGid);

        // DW is the .notdef advance; /W lists every assigned CID explicitly, so DW is only a fallback.
        int defaultWidth = FontDescriptorValues.scale(face.glyphMetrics(0).advanceWidth(), unitsPerEm);
        PdfIndirectReference cidFont = sink.add(PdfDictionary.builder()
                .putName("Type", "Font")
                .putName("Subtype", "CIDFontType2")
                .putName("BaseFont", pdfName)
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

        PdfIndirectReference toUnicode = sink.addStream(PdfDictionary.empty(),
                ToUnicodeCMap.build(cids.codePointsByCid()));

        return PdfDictionary.builder()
                .putName("Type", "Font")
                .putName("Subtype", "Type0")
                .putName("BaseFont", pdfName)
                .putName("Encoding", "Identity-H")
                .put("DescendantFonts", PdfArray.of(cidFont))
                .put("ToUnicode", toUnicode)
                .build();
    }

    private static String sanitizeName(FontFace face) {
        String raw = face.names().postScriptName();
        if (raw.isBlank()) {
            raw = face.names().fullName();
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9_.-]", "");
        return cleaned.isEmpty() ? "EmbeddedFont" : cleaned;
    }
}
