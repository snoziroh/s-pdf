package vn.fisca.pdf.writer;

import vn.fisca.pdf.backend.MissingGlyphException;
import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;
import vn.fisca.pdf.backend.PdfImage;
import vn.fisca.pdf.backend.PdfPageHandle;
import vn.fisca.pdf.backend.PdfStandardFont;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfString;

import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.Objects;

/**
 * Backend on Fisca's own writer: standard-14 fonts (WinAnsi text), whole-font embedded TrueType fonts for Unicode
 * text, RGB images, paths and transforms.
 */
public final class FiscaPdfBackend implements PdfBackend {

    private final boolean compress;

    public FiscaPdfBackend() {
        this(true);
    }

    /** @param compress Flate-compress content streams; {@code false} gives human-readable output for debugging */
    public FiscaPdfBackend(boolean compress) {
        this.compress = compress;
    }

    @Override
    public PdfDocumentHandle createDocument() {
        return new FiscaDocument(new PdfDocumentWriter(compress));
    }

    private static final class FiscaDocument implements PdfDocumentHandle {

        private final PdfDocumentWriter writer;
        private boolean closed;

        FiscaDocument(PdfDocumentWriter writer) {
            this.writer = writer;
        }

        @Override
        public PdfPageHandle addPage(double width, double height) {
            requireOpen();
            return new FiscaPage(this, writer.addPage(width, height));
        }

        @Override
        public PdfFont standardFont(PdfStandardFont font) {
            requireOpen();
            Objects.requireNonNull(font, "font");
            return new FiscaFont(this, font.baseFontName(), writer.addStandardFont(font.baseFontName()));
        }

        @Override
        public PdfFont embedTrueTypeFont(byte[] fontData) {
            requireOpen();
            TrueTypePdfFont font = TrueTypePdfFont.create(fontData);
            return new FiscaEmbeddedFont(this, font, writer.addDeferred(font::build));
        }

        @Override
        public PdfImage createRgbImage(int width, int height, byte[] rgb) {
            requireOpen();
            return new FiscaImage(this, width, height, writer.addRgbImage(width, height, rgb));
        }

        @Override
        public void write(OutputStream outputStream) {
            requireOpen();
            writer.write(outputStream);
        }

        @Override
        public void close() {
            closed = true;
        }

        void requireOpen() {
            if (closed) {
                throw new IllegalStateException("The PDF document is closed");
            }
        }
    }

    private interface Owned {
        FiscaDocument owner();
    }

    private record FiscaFont(FiscaDocument owner, String name, PdfIndirectReference reference)
            implements PdfFont, Owned {
    }

    private record FiscaEmbeddedFont(FiscaDocument owner, TrueTypePdfFont font, PdfIndirectReference reference)
            implements PdfFont, Owned {

        @Override
        public String name() {
            return font.pdfName();
        }
    }

    private record FiscaImage(FiscaDocument owner, int width, int height, PdfIndirectReference reference)
            implements PdfImage, Owned {
    }

    private static final class FiscaPage implements PdfPageHandle {

        private final FiscaCanvas canvas;

        FiscaPage(FiscaDocument owner, PdfPageBuilder page) {
            this.canvas = new FiscaCanvas(owner, page);
        }

        @Override
        public PdfCanvas canvas() {
            return canvas;
        }
    }

    private static final class FiscaCanvas implements PdfCanvas {

        private static final Charset WIN_ANSI = Charset.forName("windows-1252");

        private final FiscaDocument owner;
        private final PdfPageBuilder page;
        private final ContentStreamBuilder content;
        /** Current font per graphics-state level, so q/Q restore it as PDF does; index 0 is the page level. */
        private final java.util.List<PdfFont> fontStack = new java.util.ArrayList<>();

        private PdfFont currentFont() {
            return fontStack.get(fontStack.size() - 1);
        }

        FiscaCanvas(FiscaDocument owner, PdfPageBuilder page) {
            this.owner = owner;
            this.page = page;
            this.content = page.content();
            this.fontStack.add(null);
        }

        @Override
        public void saveState() {
            owner.requireOpen();
            content.saveState();
            fontStack.add(currentFont()); // Q restores the font that was current at q
        }

        @Override
        public void restoreState() {
            owner.requireOpen();
            content.restoreState();
            fontStack.remove(fontStack.size() - 1);
        }

        @Override
        public void beginText() {
            owner.requireOpen();
            content.beginText();
        }

        @Override
        public void endText() {
            owner.requireOpen();
            content.endText();
        }

        @Override
        public void setFont(PdfFont font, double size) {
            owner.requireOpen();
            PdfIndirectReference reference = font instanceof FiscaEmbeddedFont
                    ? own(font, FiscaEmbeddedFont.class).reference()
                    : own(font, FiscaFont.class).reference();
            content.setFont(page.useFont(reference), size);
            fontStack.set(fontStack.size() - 1, font);
        }

        @Override
        public void moveText(double x, double y) {
            owner.requireOpen();
            content.moveText(x, y);
        }

        @Override
        public void setTextMatrix(double a, double b, double c, double d, double e, double f) {
            owner.requireOpen();
            content.setTextMatrix(a, b, c, d, e, f);
        }

        @Override
        public void showText(String text) {
            owner.requireOpen();
            PdfFont font = currentFont();
            if (font == null) {
                throw new IllegalStateException("showText needs setFont first");
            }
            if (font instanceof FiscaEmbeddedFont embedded) {
                content.showEncoded(embedded.font().encode(text));
            } else {
                content.showText(PdfString.ofBytes(encodeWinAnsi(text)));
            }
        }

        @Override
        public void transform(double a, double b, double c, double d, double e, double f) {
            owner.requireOpen();
            content.transform(a, b, c, d, e, f);
        }

        @Override
        public void drawImage(PdfImage image, double x, double y, double width, double height) {
            owner.requireOpen();
            PdfName resource = page.useImage(own(image, FiscaImage.class).reference());
            content.saveState()
                    .transform(width, 0, 0, height, x, y)
                    .paintXObject(resource)
                    .restoreState();
        }

        @Override
        public void setLineWidth(double width) {
            owner.requireOpen();
            content.setLineWidth(width);
        }

        @Override
        public void setStrokeColor(double red, double green, double blue) {
            owner.requireOpen();
            content.setStrokeRgb(red, green, blue);
        }

        @Override
        public void setFillColor(double red, double green, double blue) {
            owner.requireOpen();
            content.setFillRgb(red, green, blue);
        }

        @Override
        public void moveTo(double x, double y) {
            owner.requireOpen();
            content.moveTo(x, y);
        }

        @Override
        public void lineTo(double x, double y) {
            owner.requireOpen();
            content.lineTo(x, y);
        }

        @Override
        public void rectangle(double x, double y, double width, double height) {
            owner.requireOpen();
            content.rectangle(x, y, width, height);
        }

        @Override
        public void stroke() {
            owner.requireOpen();
            content.stroke();
        }

        @Override
        public void fill() {
            owner.requireOpen();
            content.fill();
        }

        private <T extends Owned> T own(Object handle, Class<T> type) {
            if (!type.isInstance(handle)) {
                throw new IllegalArgumentException("Not a Fisca " + type.getSimpleName() + ": " + handle);
            }
            T typed = type.cast(handle);
            if (typed.owner() != owner) {
                throw new IllegalArgumentException("The handle belongs to a different document");
            }
            return typed;
        }

        private static byte[] encodeWinAnsi(String text) {
            try {
                ByteBuffer encoded = WIN_ANSI.newEncoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .encode(CharBuffer.wrap(text));
                byte[] bytes = new byte[encoded.remaining()];
                encoded.get(bytes);
                return bytes;
            } catch (CharacterCodingException e) {
                int missing = text.codePoints()
                        .filter(cp -> !WIN_ANSI.newEncoder().canEncode(Character.toString(cp)))
                        .findFirst().orElse(0xFFFD);
                throw new MissingGlyphException(missing, "standard font (WinAnsi only; embed a TrueType font for Unicode)");
            }
        }
    }
}
