package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfRectangle;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.reader.PdfContentOperation;
import vn.fisca.pdf.reader.PdfContentParser;
import vn.fisca.pdf.reader.PdfPageView;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReadLimitExceededException;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Interprets page content streams (ISO 32000-1 sections 8 and 9) far enough to report every shown glyph with its
 * position, size, font and colour, and every image drawing with its placement. Paths, clipping, shading and
 * transparency are not evaluated. Form XObjects are followed (with a depth limit and cycle check); annotation
 * appearances are not. Damaged content is skipped and counted, never fatal.
 */
public final class PdfContentExtractor {

    /** Nesting limit for form XObjects. */
    public static final int MAX_FORM_DEPTH = 16;
    /** Glyphs reported per page at most, so a hostile page cannot exhaust memory. */
    public static final int MAX_GLYPHS_PER_PAGE = 2_000_000;
    /** Image drawings reported per page at most. */
    public static final int MAX_IMAGES_PER_PAGE = 100_000;

    private final PdfReadDocument document;
    private final Map<Object, PdfFontModel> fonts = new HashMap<>();

    public PdfContentExtractor(PdfReadDocument document) {
        this.document = Objects.requireNonNull(document, "document");
    }

    /** Text and images of one page. */
    public PageContent page(int pageIndex) {
        PdfPageView page = document.page(pageIndex);
        PdfRectangle box = page.cropBox();
        Matrix display = displayMatrix(box, page.rotation());
        boolean quarter = page.rotation() == 90 || page.rotation() == 270;
        double width = quarter ? box.height() : box.width();
        double height = quarter ? box.width() : box.height();
        Run run = new Run(display, null);
        run.execute(pageContent(page, run), page.resources(), Matrix.IDENTITY, 0);
        return new PageContent(pageIndex, width, height, display, List.copyOf(run.glyphs), List.copyOf(run.images),
                run.unmapped, run.errors);
    }

    /**
     * Rewrites the page's content so that every glyph {@code erase} accepts is no longer drawn; the remaining glyphs
     * keep their exact positions (each removed glyph becomes a {@code TJ} displacement). Text inside form XObjects is
     * handled by drawing a rewritten copy of the form under a new name. Returns null when no glyph was removed.
     */
    PdfTextEraser.Rewrite rewrite(int pageIndex, java.util.function.Predicate<TextGlyph> erase) {
        Objects.requireNonNull(erase, "erase");
        PdfPageView page = document.page(pageIndex);
        Run run = new Run(displayMatrix(page.cropBox(), page.rotation()), erase);
        Frame frame = run.execute(pageContent(page, run), page.resources(), Matrix.IDENTITY, 0);
        return frame.changed() ? frame.result(run.erased) : null;
    }

    private byte[] pageContent(PdfPageView page, Run run) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (PdfStream stream : page.contentStreams()) {
            try {
                content.writeBytes(document.decode(stream));
                content.write('\n');
            } catch (PdfReadLimitExceededException e) {
                throw e;
            } catch (RuntimeException e) {
                run.errors++;
            }
        }
        return content.toByteArray();
    }

    /** Maps default user space to display space: crop box origin at the top-left, rotation applied, y down. */
    static Matrix displayMatrix(PdfRectangle box, int rotation) {
        return switch (rotation) {
            case 90 -> new Matrix(0, 1, 1, 0, -box.lly(), -box.llx());
            case 180 -> new Matrix(-1, 0, 0, 1, box.urx(), -box.lly());
            case 270 -> new Matrix(0, -1, -1, 0, box.ury(), box.urx());
            default -> new Matrix(1, 0, 0, -1, -box.llx(), box.ury());
        };
    }

    private PdfFontModel font(PdfObject key, PdfDictionary dictionary) {
        Object cacheKey = key instanceof PdfIndirectReference ? key : dictionary;
        return fonts.computeIfAbsent(cacheKey, k -> PdfFontModel.load(document, dictionary));
    }

    // ---------------------------------------------------------------------------------------------------------------

    private static final class GraphicsState implements Cloneable {
        Matrix ctm = Matrix.IDENTITY;
        int fillRgb;
        int fillComponents = 1;
        boolean fillPattern;
        PdfFontModel font;
        double fontSize = 12;
        double charSpacing;
        double wordSpacing;
        double horizontalScale = 1;
        double leading;
        double rise;
        int renderMode;

        @Override
        public GraphicsState clone() {
            try {
                return (GraphicsState) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    /** Output of one content stream being rewritten; unused (and empty) when nothing is erased. */
    private static final class Frame {
        final byte[] source;
        final Set<String> usedNames;
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final Map<String, PdfTextEraser.FormCopy> forms = new java.util.LinkedHashMap<>();
        long copied;
        int counter;

        Frame(byte[] source, Set<String> usedNames) {
            this.source = source;
            this.usedNames = usedNames;
        }

        /** Replaces the bytes from {@code start} to {@code end} with {@code replacement}. */
        void replace(long start, long end, String replacement) {
            out.write(source, (int) copied, (int) (start - copied));
            out.writeBytes((" " + replacement + "\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            copied = end;
        }

        String freshName() {
            String name;
            do {
                name = "FiscaEr" + (++counter);
            } while (usedNames.contains(name));
            usedNames.add(name);
            return name;
        }

        boolean changed() {
            return copied > 0;
        }

        PdfTextEraser.Rewrite result(int erased) {
            out.write(source, (int) copied, (int) (source.length - copied));
            return new PdfTextEraser.Rewrite(out.toByteArray(), Map.copyOf(forms), erased);
        }
    }

    private final class Run {
        final Matrix display;
        final java.util.function.Predicate<TextGlyph> erase;
        final List<TextGlyph> glyphs = new ArrayList<>();
        final List<ImagePlacement> images = new ArrayList<>();
        final Set<Object> activeForms = new HashSet<>();
        int sequence;
        int unmapped;
        int errors;
        int erased;
        /** Pieces of the {@code TJ} array being rebuilt: byte[] for kept codes, Double for displacements. */
        List<Object> pieces;
        boolean removed;

        Run(Matrix display, java.util.function.Predicate<TextGlyph> erase) {
            this.display = display;
            this.erase = erase;
        }

        Frame execute(byte[] content, PdfDictionary resources, Matrix base, int depth) {
            Deque<GraphicsState> stack = new ArrayDeque<>();
            GraphicsState gs = new GraphicsState();
            gs.ctm = base;
            Matrix tm = Matrix.IDENTITY;
            Matrix tlm = Matrix.IDENTITY;
            Frame frame = new Frame(content, erase == null ? Set.of() : names(resources));
            PdfContentParser parser = new PdfContentParser(content);
            PdfContentOperation op;
            long previousEnd = 0;
            while ((op = parser.next()) != null) {
                List<PdfObject> a = op.operands();
                long start = previousEnd;
                previousEnd = op.end();
                if (erase != null) {
                    pieces = new ArrayList<>();
                    removed = false;
                }
                try {
                    switch (op.operator()) {
                        case "q" -> {
                            if (stack.size() < 256) {
                                stack.push(gs.clone());
                            }
                        }
                        case "Q" -> {
                            if (!stack.isEmpty()) {
                                gs = stack.pop();
                            }
                        }
                        case "cm" -> {
                            if (a.size() == 6) {
                                gs.ctm = matrix(a).multiply(gs.ctm);
                            }
                        }
                        case "BT" -> {
                            tm = Matrix.IDENTITY;
                            tlm = Matrix.IDENTITY;
                        }
                        case "Tf" -> {
                            if (a.size() == 2 && a.get(0) instanceof PdfName name) {
                                gs.font = loadFont(resources, name.value());
                                gs.fontSize = num(a, 1);
                            }
                        }
                        case "Tc" -> gs.charSpacing = num(a, 0);
                        case "Tw" -> gs.wordSpacing = num(a, 0);
                        case "Tz" -> gs.horizontalScale = num(a, 0) / 100;
                        case "TL" -> gs.leading = num(a, 0);
                        case "Ts" -> gs.rise = num(a, 0);
                        case "Tr" -> gs.renderMode = (int) num(a, 0);
                        case "Td" -> {
                            tlm = Matrix.translation(num(a, 0), num(a, 1)).multiply(tlm);
                            tm = tlm;
                        }
                        case "TD" -> {
                            gs.leading = -num(a, 1);
                            tlm = Matrix.translation(num(a, 0), num(a, 1)).multiply(tlm);
                            tm = tlm;
                        }
                        case "Tm" -> {
                            if (a.size() == 6) {
                                tlm = matrix(a);
                                tm = tlm;
                            }
                        }
                        case "T*" -> {
                            tlm = Matrix.translation(0, -gs.leading).multiply(tlm);
                            tm = tlm;
                        }
                        case "Tj" -> {
                            if (!a.isEmpty() && a.get(a.size() - 1) instanceof PdfString s) {
                                tm = show(gs, tm, s.bytes());
                                if (removed) {
                                    frame.replace(start, op.end(), tj());
                                }
                            }
                        }
                        case "'" -> {
                            tlm = Matrix.translation(0, -gs.leading).multiply(tlm);
                            tm = tlm;
                            if (!a.isEmpty() && a.get(a.size() - 1) instanceof PdfString s) {
                                tm = show(gs, tm, s.bytes());
                                if (removed) {
                                    frame.replace(start, op.end(), "T* " + tj());
                                }
                            }
                        }
                        case "\"" -> {
                            if (a.size() == 3) {
                                gs.wordSpacing = num(a, 0);
                                gs.charSpacing = num(a, 1);
                            }
                            tlm = Matrix.translation(0, -gs.leading).multiply(tlm);
                            tm = tlm;
                            if (!a.isEmpty() && a.get(a.size() - 1) instanceof PdfString s) {
                                tm = show(gs, tm, s.bytes());
                                if (removed) {
                                    frame.replace(start, op.end(), number(gs.wordSpacing) + " Tw " + number(gs.charSpacing)
                                            + " Tc T* " + tj());
                                }
                            }
                        }
                        case "TJ" -> {
                            if (!a.isEmpty() && a.get(0) instanceof PdfArray array) {
                                for (PdfObject item : array.items()) {
                                    if (item instanceof PdfString s) {
                                        tm = show(gs, tm, s.bytes());
                                    } else if (item instanceof PdfNumber n) {
                                        if (pieces != null) {
                                            pieces.add(n.value().doubleValue());
                                        }
                                        double adjust = -n.value().doubleValue() / 1000 * gs.fontSize;
                                        tm = gs.font != null && gs.font.vertical()
                                                ? Matrix.translation(0, adjust).multiply(tm)
                                                : Matrix.translation(adjust * gs.horizontalScale, 0).multiply(tm);
                                    }
                                }
                                if (removed) {
                                    frame.replace(start, op.end(), tj());
                                }
                            }
                        }
                        case "g" -> setFill(gs, a, 1);
                        case "rg" -> setFill(gs, a, 3);
                        case "k" -> setFill(gs, a, 4);
                        case "cs" -> {
                            gs.fillPattern = false;
                            if (!a.isEmpty() && a.get(0) instanceof PdfName name) {
                                gs.fillComponents = components(resources, name.value());
                                gs.fillRgb = gs.fillComponents == 4 ? 0 : 0;
                                gs.fillPattern = gs.fillComponents == 0;
                            }
                        }
                        case "sc", "scn" -> {
                            int count = 0;
                            for (PdfObject operand : a) {
                                if (operand instanceof PdfNumber) {
                                    count++;
                                }
                            }
                            if (!gs.fillPattern && count > 0) {
                                if (gs.fillComponents == 1 && count == 1 && gs.fillComponents != -1) {
                                    setFill(gs, a, 1);
                                } else if (count == 3 || count == 4) {
                                    setFill(gs, a, count);
                                } else if (count == 1) {
                                    // A one-component special colour space (Separation): tint 1 is full ink.
                                    double tint = num(a, 0);
                                    gs.fillRgb = gray(1 - tint);
                                }
                            }
                        }
                        case "Do" -> {
                            if (!a.isEmpty() && a.get(0) instanceof PdfName name) {
                                Frame inner = drawXObject(gs, resources, name.value(), depth);
                                if (inner != null && inner.changed() && erase != null) {
                                    PdfIndirectReference reference = formReference(resources, name.value());
                                    if (reference != null) {
                                        String copy = frame.freshName();
                                        frame.forms.put(copy, new PdfTextEraser.FormCopy(reference, inner.result(0)));
                                        frame.replace(start, op.end(), "/" + copy + " Do");
                                    }
                                }
                            }
                        }
                        case "BI" -> {
                            if (op.inlineImage() != null && images.size() < MAX_IMAGES_PER_PAGE) {
                                images.add(placement(null, null, op.inlineImage(), resources, gs));
                            }
                        }
                        default -> {
                        }
                    }
                } catch (PdfReadLimitExceededException e) {
                    throw e;
                } catch (RuntimeException e) {
                    errors++;
                }
            }
            errors += parser.recoveredErrors();
            if (erase != null) {
                pieces = null;
            }
            return frame;
        }

        /** The names of the XObjects in {@code resources}, so copies get names that are not taken. */
        private Set<String> names(PdfDictionary resources) {
            Set<String> names = new HashSet<>();
            PdfDictionary xobjects = Values.dictionary(document, resources, "XObject");
            if (xobjects != null) {
                for (PdfName name : xobjects.entries().keySet()) {
                    names.add(name.value());
                }
            }
            return names;
        }

        private PdfIndirectReference formReference(PdfDictionary resources, String name) {
            PdfDictionary xobjects = Values.dictionary(document, resources, "XObject");
            return xobjects != null && xobjects.get(name) instanceof PdfIndirectReference reference ? reference : null;
        }

        /** The {@code TJ} operation that draws the kept codes of the current operation at their old positions. */
        private String tj() {
            StringBuilder out = new StringBuilder("[");
            java.io.ByteArrayOutputStream codes = new java.io.ByteArrayOutputStream();
            double shift = 0;
            boolean pendingShift = false;
            for (Object piece : pieces) {
                if (piece instanceof byte[] bytes) {
                    if (pendingShift) {
                        out.append(' ').append(number(shift)).append(' ');
                        shift = 0;
                        pendingShift = false;
                    }
                    codes.writeBytes(bytes);
                } else {
                    if (codes.size() > 0) {
                        out.append(hex(codes.toByteArray()));
                        codes.reset();
                    }
                    shift += (Double) piece;
                    pendingShift = true;
                }
            }
            if (codes.size() > 0) {
                out.append(hex(codes.toByteArray()));
            }
            if (pendingShift) {
                out.append(' ').append(number(shift));
            }
            return out.append("] TJ").toString();
        }

        private PdfFontModel loadFont(PdfDictionary resources, String name) {
            PdfDictionary fontsDictionary = Values.dictionary(document, resources, "Font");
            if (fontsDictionary == null) {
                errors++;
                return null;
            }
            PdfObject raw = fontsDictionary.get(name);
            PdfDictionary dictionary = Values.dictionary(document, raw);
            if (dictionary == null) {
                errors++;
                return null;
            }
            return font(raw, dictionary);
        }

        private Matrix show(GraphicsState gs, Matrix tm, byte[] string) {
            PdfFontModel font = gs.font;
            if (font == null) {
                font = PdfFontModel.SimpleFont.fallback();
                gs.font = font;
            }
            double size = gs.fontSize;
            double th = gs.horizontalScale;
            int offset = 0;
            while (offset < string.length) {
                int codeStart = offset;
                CMap.Code code = font.next(string, offset);
                offset += Math.max(1, code.length());
                offset = Math.min(offset, string.length);
                double w0 = font.width(code);
                boolean space = font.isWordSpace(code);
                Matrix trm = new Matrix(size * th, 0, 0, size, 0, gs.rise).multiply(tm).multiply(gs.ctm)
                        .multiply(display);
                if (pieces != null) {
                    TextGlyph glyph = glyph(gs, font, code, trm, w0, false);
                    double advance = font.vertical()
                            ? -w0Vertical() * size + gs.charSpacing + (space ? gs.wordSpacing : 0)
                            : w0 * size + gs.charSpacing + (space ? gs.wordSpacing : 0);
                    if (size != 0 && erase.test(glyph)) {
                        // TJ moves by -n/1000 * Tfs (times Th horizontally), the same as showing the glyph did
                        pieces.add(-advance * 1000 / size);
                        removed = true;
                        erased++;
                    } else {
                        pieces.add(java.util.Arrays.copyOfRange(string, codeStart, offset));
                    }
                } else if (glyphs.size() < MAX_GLYPHS_PER_PAGE) {
                    glyphs.add(glyph(gs, font, code, trm, w0, true));
                }
                if (font.vertical()) {
                    double ty = -w0Vertical() * size + gs.charSpacing + (space ? gs.wordSpacing : 0);
                    tm = Matrix.translation(0, ty).multiply(tm);
                } else {
                    double tx = (w0 * size + gs.charSpacing + (space ? gs.wordSpacing : 0)) * th;
                    tm = Matrix.translation(tx, 0).multiply(tm);
                }
            }
            return tm;
        }

        private TextGlyph glyph(GraphicsState gs, PdfFontModel font, CMap.Code code, Matrix trm, double w0,
                                boolean count) {
            String text = font.unicode(code);
            if (text == null) {
                if (count) {
                    unmapped++;
                }
                text = "";
            }
            double angle = Math.atan2(trm.b(), trm.a());
            double em = Math.abs(trm.a() * trm.d() - trm.b() * trm.c());
            double visualSize = trm.scaleX() > 0 ? em / trm.scaleX() * font.sizeFactor() : 0;
            double width = w0 * trm.scaleX();
            boolean invisible = gs.renderMode == 3 || gs.renderMode == 7;
            FontInfo info = font.info;
            if (gs.renderMode == 2 || gs.renderMode == 6) {
                info = info.withBold();
            }
            return new TextGlyph(text, trm.e(), trm.f(), width, visualSize, angle, info, gs.fillRgb, invisible,
                    sequence++);
        }

        private double w0Vertical() {
            return 1; // default /DW2 vertical displacement: -1000 glyph units
        }

        private Frame drawXObject(GraphicsState gs, PdfDictionary resources, String name, int depth) {
            PdfDictionary xobjects = Values.dictionary(document, resources, "XObject");
            if (xobjects == null) {
                errors++;
                return null;
            }
            PdfObject raw = xobjects.get(name);
            PdfObject resolved = raw == null ? null : document.resolve(raw);
            if (!(resolved instanceof PdfStream stream)) {
                errors++;
                return null;
            }
            String subtype = Values.name(document, stream.dictionary(), "Subtype");
            PdfIndirectReference reference = raw instanceof PdfIndirectReference r ? r : null;
            if ("Image".equals(subtype)) {
                if (images.size() < MAX_IMAGES_PER_PAGE) {
                    images.add(placement(stream, reference, null, resources, gs));
                }
            } else if ("Form".equals(subtype)) {
                Object key = reference != null ? reference : stream;
                if (depth >= MAX_FORM_DEPTH || !activeForms.add(key)) {
                    errors++;
                    return null;
                }
                try {
                    Matrix formMatrix = Values.matrix(document, Values.array(document, stream.dictionary(), "Matrix"),
                            Matrix.IDENTITY);
                    PdfDictionary formResources = Values.dictionary(document, stream.dictionary(), "Resources");
                    byte[] data = document.decode(stream);
                    // The text state does not carry into a form; the caller's pieces are restored afterwards
                    List<Object> outerPieces = pieces;
                    boolean outerRemoved = removed;
                    try {
                        return execute(data, formResources != null ? formResources : resources,
                                formMatrix.multiply(gs.ctm), depth + 1);
                    } finally {
                        pieces = outerPieces;
                        removed = outerRemoved;
                    }
                } finally {
                    activeForms.remove(key);
                }
            }
            return null;
        }

        private ImagePlacement placement(PdfStream stream, PdfIndirectReference reference,
                                         vn.fisca.pdf.reader.PdfInlineImage inline, PdfDictionary resources,
                                         GraphicsState gs) {
            Matrix m = gs.ctm.multiply(display);
            double[] xs = {m.e(), m.a() + m.e(), m.c() + m.e(), m.a() + m.c() + m.e()};
            double[] ys = {m.f(), m.b() + m.f(), m.d() + m.f(), m.b() + m.d() + m.f()};
            double minX = Math.min(Math.min(xs[0], xs[1]), Math.min(xs[2], xs[3]));
            double maxX = Math.max(Math.max(xs[0], xs[1]), Math.max(xs[2], xs[3]));
            double minY = Math.min(Math.min(ys[0], ys[1]), Math.min(ys[2], ys[3]));
            double maxY = Math.max(Math.max(ys[0], ys[1]), Math.max(ys[2], ys[3]));
            return new ImagePlacement(stream, reference, inline, resources, gs.ctm, minX, minY, maxX - minX,
                    maxY - minY, gs.fillRgb, sequence++);
        }

        private int components(PdfDictionary resources, String name) {
            switch (name) {
                case "DeviceGray", "CalGray", "G":
                    return 1;
                case "DeviceRGB", "CalRGB", "RGB", "Lab":
                    return 3;
                case "DeviceCMYK", "CMYK":
                    return 4;
                case "Pattern":
                    return 0;
                default:
                    break;
            }
            PdfDictionary spaces = Values.dictionary(document, resources, "ColorSpace");
            PdfObject space = spaces == null ? null : Values.get(document, spaces, name);
            if (space instanceof PdfName named) {
                return components(null, named.value());
            }
            if (space instanceof PdfArray array && array.size() > 0
                    && document.resolve(array.items().get(0)) instanceof PdfName family) {
                return switch (family.value()) {
                    case "ICCBased" -> {
                        PdfObject profile = array.size() > 1 ? document.resolve(array.items().get(1)) : null;
                        yield profile instanceof PdfStream s ? (int) Values.number(document, s.dictionary(), "N", 3) : 3;
                    }
                    case "CalGray" -> 1;
                    case "CalRGB", "Lab" -> 3;
                    case "Pattern" -> 0;
                    case "Separation", "Indexed" -> -1;
                    case "DeviceN" -> -1;
                    default -> 3;
                };
            }
            return 3;
        }

        private void setFill(GraphicsState gs, List<PdfObject> a, int count) {
            if (count == 1) {
                gs.fillRgb = gray(num(a, 0));
            } else if (count == 3) {
                gs.fillRgb = rgb(num(a, 0), num(a, 1), num(a, 2));
            } else if (count == 4) {
                double c = num(a, 0);
                double mm = num(a, 1);
                double y = num(a, 2);
                double k = num(a, 3);
                gs.fillRgb = rgb((1 - c) * (1 - k), (1 - mm) * (1 - k), (1 - y) * (1 - k));
            }
        }
    }

    private static int gray(double g) {
        return rgb(g, g, g);
    }

    private static int rgb(double r, double g, double b) {
        return (channel(r) << 16) | (channel(g) << 8) | channel(b);
    }

    private static int channel(double v) {
        if (Double.isNaN(v)) {
            return 0;
        }
        return (int) Math.round(Math.max(0, Math.min(1, v)) * 255);
    }

    private static double num(List<PdfObject> operands, int index) {
        if (index < operands.size() && operands.get(index) instanceof PdfNumber number) {
            return number.value().doubleValue();
        }
        return 0;
    }

    /** A number for a content stream: plain decimal, at most 4 decimals, no exponent. */
    static String number(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        String text = java.math.BigDecimal.valueOf(Math.round(value * 10000) / 10000.0).stripTrailingZeros()
                .toPlainString();
        return "-0".equals(text) ? "0" : text;
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2 + 2).append('<');
        for (byte b : bytes) {
            out.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return out.append('>').toString();
    }

    private static Matrix matrix(List<PdfObject> a) {
        return new Matrix(num(a, 0), num(a, 1), num(a, 2), num(a, 3), num(a, 4), num(a, 5));
    }
}
