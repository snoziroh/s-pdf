package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.reader.PdfReadDocument;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The parts of a PDF font that text extraction needs: how a string splits into codes, the Unicode text and the
 * horizontal displacement of each code. Glyph outlines are never read. Every font dictionary, however malformed,
 * gives a usable model; what cannot be determined falls back to guesses (width 0.5 em, Latin-1 text).
 */
abstract class PdfFontModel {

    private static final Pattern SUBSET = Pattern.compile("^[A-Z]{6}\\+");
    private static final Pattern TYPE1_ENCODING = Pattern.compile("dup\\s+(\\d+)\\s*/([^\\s/\\[\\]{}()<>]+)\\s+put");

    final FontInfo info;
    final CMap toUnicode;

    PdfFontModel(FontInfo info, CMap toUnicode) {
        this.info = info;
        this.toUnicode = toUnicode;
    }

    /** Reads the next code of a shown string. */
    abstract CMap.Code next(byte[] string, int offset);

    /** Unicode text for a code, or {@code null} when it cannot be determined. */
    abstract String unicode(CMap.Code code);

    /** Horizontal displacement w0 in text space units (glyph width / 1000 for all but Type 3). */
    abstract double width(CMap.Code code);

    /** Vertical writing mode (Type 0 with a -V CMap). */
    boolean vertical() {
        return false;
    }

    /** Multiplier from the text font size to the visual em size (Type 3 fonts may differ from 1). */
    double sizeFactor() {
        return 1;
    }

    /** Word spacing applies to the single-byte code 32 (ISO 32000-1 section 9.3.3). */
    boolean isWordSpace(CMap.Code code) {
        return code.length() == 1 && code.value() == 32;
    }

    static PdfFontModel load(PdfReadDocument document, PdfDictionary font) {
        try {
            String subtype = Values.name(document, font, "Subtype");
            if ("Type0".equals(subtype)) {
                return Type0Font.load(document, font);
            }
            return SimpleFont.load(document, font, subtype);
        } catch (RuntimeException e) {
            return SimpleFont.fallback();
        }
    }

    static String stripSubset(String name) {
        return name == null ? null : SUBSET.matcher(name).replaceFirst("");
    }

    static CMap toUnicode(PdfReadDocument document, PdfDictionary font) {
        PdfObject value = Values.get(document, font, "ToUnicode");
        if (value instanceof PdfStream stream) {
            try {
                CMap map = CMap.parse(document.decode(stream));
                return map.hasUnicode() ? map : null;
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    static FontInfo info(PdfReadDocument document, String baseFont, PdfDictionary descriptor) {
        String base = stripSubset(baseFont);
        if (base == null || base.isBlank()) {
            base = "Unknown";
        }
        int flags = (int) Values.number(document, descriptor, "Flags", 0);
        double weight = Values.number(document, descriptor, "FontWeight", 0);
        double italicAngle = Values.number(document, descriptor, "ItalicAngle", 0);
        String lower = base.toLowerCase(Locale.ROOT);
        boolean bold = lower.contains("bold") || lower.contains("black") || lower.contains("heavy")
                || lower.contains("semibold") || lower.contains("demi") || weight >= 600 || (flags & 0x40000) != 0;
        boolean italic = lower.contains("italic") || lower.contains("oblique") || lower.contains("-it")
                || (flags & 0x40) != 0 || Math.abs(italicAngle) > 0.5;
        String family = family(document, base, descriptor);
        String familyLower = family.toLowerCase(Locale.ROOT);
        boolean serif = (flags & 0x2) != 0 || familyLower.contains("times") || familyLower.contains("serif")
                && !familyLower.contains("sans") || familyLower.contains("georgia") || familyLower.contains("cambria")
                || familyLower.contains("garamond");
        boolean mono = (flags & 0x1) != 0 || familyLower.contains("courier") || familyLower.contains("mono")
                || familyLower.contains("consolas");
        return new FontInfo(family, base, bold, italic, serif, mono);
    }

    private static String family(PdfReadDocument document, String base, PdfDictionary descriptor) {
        byte[] stored = Values.string(Values.get(document, descriptor, "FontFamily"));
        String name;
        if (stored != null && stored.length > 0) {
            name = new String(stored, StandardCharsets.ISO_8859_1).trim();
        } else {
            name = base;
            int cut = indexOfAny(name, ",-");
            if (cut > 0) {
                name = name.substring(0, cut);
            }
            name = name.replaceAll("(PSMT|PS|MT)$", "");
            name = name.replaceAll("(?<=[a-z])(?=[A-Z])", " ").trim();
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "helvetica", "helvetica neue", "arial" -> "Arial";
            case "times", "times roman", "times new roman" -> "Times New Roman";
            case "courier", "courier new" -> "Courier New";
            case "" -> "Arial";
            default -> name;
        };
    }

    private static int indexOfAny(String text, String chars) {
        for (int i = 0; i < text.length(); i++) {
            if (chars.indexOf(text.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** Type 1, MMType1, TrueType and Type 3 fonts: one byte per code. */
    static final class SimpleFont extends PdfFontModel {

        private final String[] glyphNames;
        private final String[] unicode;
        private final double[] widths;
        private final double sizeFactor;

        private SimpleFont(FontInfo info, CMap toUnicode, String[] glyphNames, String[] unicode, double[] widths,
                           double sizeFactor) {
            super(info, toUnicode);
            this.glyphNames = glyphNames;
            this.unicode = unicode;
            this.widths = widths;
            this.sizeFactor = sizeFactor;
        }

        static SimpleFont fallback() {
            String[] names = BaseEncodings.table(BaseEncodings.WIN_ANSI);
            String[] text = new String[256];
            double[] widths = new double[256];
            for (int i = 0; i < 256; i++) {
                text[i] = names[i] == null ? null : GlyphList.unicode(names[i]);
                widths[i] = 0.5;
            }
            return new SimpleFont(FontInfo.UNKNOWN, null, names, text, widths, 1);
        }

        static SimpleFont load(PdfReadDocument document, PdfDictionary font, String subtype) {
            boolean type3 = "Type3".equals(subtype);
            boolean trueType = "TrueType".equals(subtype);
            String baseFont = Values.name(document, font, "BaseFont");
            if (type3 && baseFont == null) {
                baseFont = Values.name(document, font, "Name");
            }
            PdfDictionary descriptor = Values.dictionary(document, font, "FontDescriptor");
            String stripped = stripSubset(baseFont);
            Core14Fonts.Metrics standard = Core14Fonts.find(stripped);
            FontInfo info = info(document, baseFont == null ? "Type3" : baseFont, descriptor);
            if (standard != null && descriptor == null) {
                info = new FontInfo(info.family(), info.baseFont(), info.bold() || standard.bold(),
                        info.italic() || standard.italic(), standard.serif(), standard.fixedPitch());
            }
            int flags = (int) Values.number(document, descriptor, "Flags", 0);
            boolean symbolic = (flags & 0x4) != 0 && (flags & 0x20) == 0
                    || standard != null && standard.symbolic();
            boolean zapf = stripped != null && stripped.startsWith("ZapfDingbats");

            // Encoding: base table, then /Differences.
            String[] names = null;
            PdfObject encoding = Values.get(document, font, "Encoding");
            PdfArray differences = null;
            if (encoding instanceof PdfName name) {
                names = BaseEncodings.table(name.value());
            } else if (encoding instanceof PdfDictionary dictionary) {
                String baseEncoding = Values.name(document, dictionary, "BaseEncoding");
                if (baseEncoding != null) {
                    names = BaseEncodings.table(baseEncoding);
                }
                differences = Values.array(document, dictionary, "Differences");
            }
            boolean explicitBase = names != null;
            if (names == null) {
                names = builtInEncoding(document, descriptor, standard);
            }
            if (names == null) {
                names = BaseEncodings.table(symbolic && trueType ? BaseEncodings.WIN_ANSI
                        : trueType ? BaseEncodings.WIN_ANSI : BaseEncodings.STANDARD);
                if (symbolic && !trueType) {
                    names = new String[256];
                }
            }
            if (differences != null) {
                int code = 0;
                for (PdfObject item : differences.items()) {
                    PdfObject value = document.resolve(item);
                    if (value instanceof PdfNumber number) {
                        code = number.value().intValue();
                    } else if (value instanceof PdfName name && code >= 0 && code < 256) {
                        names[code++] = name.value();
                    }
                }
            }

            CMap toUnicode = toUnicode(document, font);
            TrueTypeCmap cmap = null;
            if (trueType && (symbolic || differences != null || !explicitBase)) {
                cmap = trueTypeCmap(document, descriptor);
            }
            String[] text = new String[256];
            for (int code = 0; code < 256; code++) {
                String value = null;
                if (toUnicode != null) {
                    value = toUnicode.unicode(new CMap.Code(code, 1));
                }
                if (value == null && names[code] != null) {
                    value = GlyphList.unicode(names[code], zapf);
                }
                if (value == null && cmap != null) {
                    Integer glyph = cmap.symbolGlyphs.get(0xF000 + code);
                    if (glyph == null) {
                        glyph = cmap.symbolGlyphs.get(code);
                    }
                    if (glyph == null) {
                        glyph = cmap.macGlyphs.get(code);
                    }
                    if (glyph != null) {
                        value = cmap.unicodeByGlyph.get(glyph);
                    }
                }
                if (value == null && !symbolic && names[code] == null && code >= 32 && code < 127) {
                    value = String.valueOf((char) code);
                }
                text[code] = value;
            }

            // Widths.
            double sizeFactor = 1;
            double widthScale = 0.001;
            if (type3) {
                Matrix fontMatrix = Values.matrix(document, Values.array(document, font, "FontMatrix"),
                        new Matrix(0.001, 0, 0, 0.001, 0, 0));
                widthScale = fontMatrix.a();
                sizeFactor = Math.abs(fontMatrix.d()) * 1000;
                if (sizeFactor <= 0 || Double.isNaN(sizeFactor)) {
                    sizeFactor = 1;
                }
            }
            double missing = Values.number(document, descriptor, "MissingWidth", -1);
            double[] widths = new double[256];
            double[] declared = Values.numbers(document, Values.array(document, font, "Widths"));
            int first = (int) Values.number(document, font, "FirstChar", 0);
            for (int code = 0; code < 256; code++) {
                double width = -1;
                if (declared != null && code >= first && code - first < declared.length) {
                    width = declared[code - first];
                }
                if (width < 0 && standard != null) {
                    width = standard.width(names[code] != null ? names[code] : standard.builtInEncoding()[code]);
                }
                if (width < 0) {
                    width = missing >= 0 ? missing : declared != null ? 0 : type3 ? 0 : 500;
                }
                widths[code] = width * widthScale;
            }
            return new SimpleFont(info, toUnicode, names, text, widths, sizeFactor);
        }

        private static String[] builtInEncoding(PdfReadDocument document, PdfDictionary descriptor,
                                                Core14Fonts.Metrics standard) {
            PdfObject fontFile = Values.get(document, descriptor, "FontFile");
            if (fontFile instanceof PdfStream stream) {
                try {
                    byte[] program = document.decode(stream);
                    int clear = (int) Math.min(program.length, Values.number(document,
                            stream.dictionary(), "Length1", program.length));
                    String text = new String(program, 0, clear, StandardCharsets.ISO_8859_1);
                    if (text.contains("/Encoding StandardEncoding")) {
                        return BaseEncodings.table(BaseEncodings.STANDARD);
                    }
                    Matcher matcher = TYPE1_ENCODING.matcher(text);
                    String[] names = new String[256];
                    boolean any = false;
                    while (matcher.find()) {
                        int code = Integer.parseInt(matcher.group(1));
                        if (code < 256) {
                            names[code] = matcher.group(2);
                            any = true;
                        }
                    }
                    if (any) {
                        return names;
                    }
                } catch (RuntimeException ignored) {
                    // fall through to the standard font or the default
                }
            }
            return standard == null ? null : standard.builtInEncoding().clone();
        }

        @Override
        CMap.Code next(byte[] string, int offset) {
            return new CMap.Code(string[offset] & 0xFF, 1);
        }

        @Override
        String unicode(CMap.Code code) {
            return unicode[code.value() & 0xFF];
        }

        @Override
        double width(CMap.Code code) {
            return widths[code.value() & 0xFF];
        }

        @Override
        double sizeFactor() {
            return sizeFactor;
        }

        String glyphName(int code) {
            return glyphNames[code & 0xFF];
        }
    }

    static TrueTypeCmap trueTypeCmap(PdfReadDocument document, PdfDictionary descriptor) {
        PdfObject file = Values.get(document, descriptor, "FontFile2");
        if (!(file instanceof PdfStream)) {
            PdfObject file3 = Values.get(document, descriptor, "FontFile3");
            if (file3 instanceof PdfStream stream && "OpenType".equals(Values.name(document, stream.dictionary(),
                    "Subtype"))) {
                file = stream;
            }
        }
        if (file instanceof PdfStream stream) {
            try {
                return TrueTypeCmap.parse(document.decode(stream));
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** Composite fonts: codes through a CMap to CIDs, widths from /W, text from /ToUnicode or the font's cmap. */
    static final class Type0Font extends PdfFontModel {

        private final CMap encoding;
        private final Map<Integer, Double> widths;
        private final double defaultWidth;
        private final Map<Integer, String> unicodeByGlyph;
        private final int[] cidToGid;

        private Type0Font(FontInfo info, CMap toUnicode, CMap encoding, Map<Integer, Double> widths,
                          double defaultWidth, Map<Integer, String> unicodeByGlyph, int[] cidToGid) {
            super(info, toUnicode);
            this.encoding = encoding;
            this.widths = widths;
            this.defaultWidth = defaultWidth;
            this.unicodeByGlyph = unicodeByGlyph;
            this.cidToGid = cidToGid;
        }

        static Type0Font load(PdfReadDocument document, PdfDictionary font) {
            CMap encoding;
            PdfObject encodingValue = Values.get(document, font, "Encoding");
            if (encodingValue instanceof PdfName name) {
                encoding = CMap.predefined(name.value());
            } else if (encodingValue instanceof PdfStream stream) {
                encoding = CMap.parse(document.decode(stream));
            } else {
                encoding = CMap.identity(false);
            }
            PdfArray descendants = Values.array(document, font, "DescendantFonts");
            PdfDictionary cidFont = descendants == null || descendants.size() == 0 ? null
                    : Values.dictionary(document, descendants.items().get(0));
            PdfDictionary descriptor = Values.dictionary(document, cidFont, "FontDescriptor");
            String baseFont = Values.name(document, cidFont, "BaseFont");
            if (baseFont == null) {
                baseFont = Values.name(document, font, "BaseFont");
            }
            if (baseFont != null) {
                baseFont = baseFont.replaceAll("-Identity-[HV]$", "");
            }
            FontInfo info = info(document, baseFont, descriptor);

            double defaultWidth = Values.number(document, cidFont, "DW", 1000) / 1000;
            Map<Integer, Double> widths = new HashMap<>();
            PdfArray w = Values.array(document, cidFont, "W");
            if (w != null) {
                int i = 0;
                while (i < w.size()) {
                    PdfObject first = document.resolve(w.items().get(i));
                    if (!(first instanceof PdfNumber start) || i + 1 >= w.size()) {
                        break;
                    }
                    PdfObject second = document.resolve(w.items().get(i + 1));
                    if (second instanceof PdfArray list) {
                        int cid = start.value().intValue();
                        for (PdfObject item : list.items()) {
                            if (widths.size() < CMap.MAX_ENTRIES) {
                                widths.put(cid++, Values.number(document, item, 0) / 1000);
                            }
                        }
                        i += 2;
                    } else if (second instanceof PdfNumber end && i + 2 < w.size()) {
                        double width = Values.number(document, w.items().get(i + 2), 0) / 1000;
                        int last = end.value().intValue();
                        for (int cid = start.value().intValue(); cid <= last
                                && widths.size() < CMap.MAX_ENTRIES; cid++) {
                            widths.put(cid, width);
                        }
                        i += 3;
                    } else {
                        break;
                    }
                }
            }

            CMap toUnicode = toUnicode(document, font);
            Map<Integer, String> unicodeByGlyph = Map.of();
            int[] cidToGid = null;
            if (toUnicode == null) {
                TrueTypeCmap cmap = trueTypeCmap(document, descriptor);
                if (cmap != null) {
                    unicodeByGlyph = cmap.unicodeByGlyph;
                }
                PdfObject map = Values.get(document, cidFont, "CIDToGIDMap");
                if (map instanceof PdfStream stream) {
                    try {
                        byte[] bytes = document.decode(stream);
                        cidToGid = new int[bytes.length / 2];
                        for (int i = 0; i < cidToGid.length; i++) {
                            cidToGid[i] = ((bytes[2 * i] & 0xFF) << 8) | (bytes[2 * i + 1] & 0xFF);
                        }
                    } catch (RuntimeException ignored) {
                        cidToGid = null;
                    }
                }
            }
            return new Type0Font(info, toUnicode, encoding, widths, defaultWidth, unicodeByGlyph, cidToGid);
        }

        @Override
        CMap.Code next(byte[] string, int offset) {
            return encoding.read(string, offset);
        }

        @Override
        String unicode(CMap.Code code) {
            if (toUnicode != null) {
                return toUnicode.unicode(code);
            }
            int cid = encoding.cid(code);
            int gid = cidToGid == null ? cid : cid < cidToGid.length ? cidToGid[cid] : 0;
            return unicodeByGlyph.get(gid);
        }

        @Override
        double width(CMap.Code code) {
            Double width = widths.get(encoding.cid(code));
            return width == null ? defaultWidth : width;
        }

        @Override
        boolean vertical() {
            return encoding.isVertical();
        }
    }
}
