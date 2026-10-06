package vn.fisca.pdf.backend.pdfbox;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;
import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;
import vn.fisca.pdf.backend.PdfImage;
import vn.fisca.pdf.backend.PdfPageHandle;
import vn.fisca.pdf.backend.PdfStandardFont;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.zip.DeflaterOutputStream;

/**
 * Backend on Apache PDFBox. Nothing outside this module may use PDFBox drawing types; removing PDFBox from the
 * project means removing this module.
 */
public final class PdfBoxBackend implements PdfBackend {

    @Override
    public PdfDocumentHandle createDocument() {
        return new PdfBoxDocument(new PDDocument());
    }

    private static final class PdfBoxDocument implements PdfDocumentHandle {

        private final PDDocument document;
        private final List<PdfBoxCanvas> canvases = new ArrayList<>();
        private boolean closed;

        PdfBoxDocument(PDDocument document) {
            this.document = document;
        }

        @Override
        public PdfPageHandle addPage(double width, double height) {
            requireOpen();
            PDPage page = new PDPage(new PDRectangle((float) width, (float) height));
            document.addPage(page);
            try {
                PdfBoxCanvas canvas = new PdfBoxCanvas(this, new PDPageContentStream(document, page));
                canvases.add(canvas);
                return () -> canvas;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public PdfFont standardFont(PdfStandardFont font) {
            requireOpen();
            Objects.requireNonNull(font, "font");
            Standard14Fonts.FontName name = Standard14Fonts.FontName.valueOf(font.name());
            return new PdfBoxFont(this, font.baseFontName(), new PDType1Font(name));
        }

        @Override
        public PdfFont embedTrueTypeFont(byte[] fontData) {
            requireOpen();
            try {
                PDType0Font font = PDType0Font.load(document, new ByteArrayInputStream(fontData), false);
                return new PdfBoxFont(this, font.getName(), font);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public PdfImage createRgbImage(int width, int height, byte[] rgb) {
            requireOpen();
            if (width < 1 || height < 1 || (long) width * height * 3 != rgb.length) {
                throw new IllegalArgumentException(
                        "Expected %d RGB bytes for %dx%d but got %d".formatted((long) width * height * 3, width,
                                height, rgb.length));
            }
            try {
                ByteArrayOutputStream flate = new ByteArrayOutputStream();
                try (DeflaterOutputStream deflater = new DeflaterOutputStream(flate)) {
                    deflater.write(rgb);
                }
                PDImageXObject image = new PDImageXObject(document, new ByteArrayInputStream(flate.toByteArray()),
                        COSName.FLATE_DECODE, width, height, 8, PDDeviceRGB.INSTANCE);
                return new PdfBoxImage(this, width, height, image);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void write(OutputStream outputStream) {
            requireOpen();
            if (document.getNumberOfPages() == 0) {
                throw new IllegalStateException("A PDF document needs at least one page");
            }
            try {
                for (PdfBoxCanvas canvas : canvases) {
                    canvas.finish();
                }
                document.save(outputStream);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                for (PdfBoxCanvas canvas : canvases) {
                    canvas.finish();
                }
                document.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        void requireOpen() {
            if (closed) {
                throw new IllegalStateException("The PDF document is closed");
            }
        }
    }

    private interface Owned {
        PdfBoxDocument owner();
    }

    private record PdfBoxFont(PdfBoxDocument owner, String name, PDFont font) implements PdfFont, Owned {
    }

    private record PdfBoxImage(PdfBoxDocument owner, int width, int height, PDImageXObject image)
            implements PdfImage, Owned {
    }

    private static final class PdfBoxCanvas implements PdfCanvas {

        private final PdfBoxDocument owner;
        private final PDPageContentStream stream;
        private boolean finished;

        PdfBoxCanvas(PdfBoxDocument owner, PDPageContentStream stream) {
            this.owner = owner;
            this.stream = stream;
        }

        void finish() throws IOException {
            if (!finished) {
                finished = true;
                stream.close();
            }
        }

        private void run(IoAction action) {
            owner.requireOpen();
            if (finished) {
                throw new IllegalStateException("The page was already written; it can no longer be drawn on");
            }
            try {
                action.run();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @FunctionalInterface
        private interface IoAction {
            void run() throws IOException;
        }

        @Override
        public void saveState() {
            run(stream::saveGraphicsState);
        }

        @Override
        public void restoreState() {
            run(stream::restoreGraphicsState);
        }

        @Override
        public void beginText() {
            run(stream::beginText);
        }

        @Override
        public void endText() {
            run(stream::endText);
        }

        @Override
        public void setFont(PdfFont font, double size) {
            PdfBoxFont own = own(font, PdfBoxFont.class);
            run(() -> stream.setFont(own.font(), (float) size));
        }

        @Override
        public void moveText(double x, double y) {
            run(() -> stream.newLineAtOffset((float) x, (float) y));
        }

        @Override
        public void setTextMatrix(double a, double b, double c, double d, double e, double f) {
            run(() -> stream.setTextMatrix(matrix(a, b, c, d, e, f)));
        }

        @Override
        public void showText(String text) {
            run(() -> stream.showText(text));
        }

        @Override
        public void transform(double a, double b, double c, double d, double e, double f) {
            run(() -> stream.transform(matrix(a, b, c, d, e, f)));
        }

        @Override
        public void drawImage(PdfImage image, double x, double y, double width, double height) {
            PdfBoxImage own = own(image, PdfBoxImage.class);
            run(() -> stream.drawImage(own.image(), (float) x, (float) y, (float) width, (float) height));
        }

        @Override
        public void setLineWidth(double width) {
            run(() -> stream.setLineWidth((float) width));
        }

        @Override
        public void setStrokeColor(double red, double green, double blue) {
            run(() -> stream.setStrokingColor((float) red, (float) green, (float) blue));
        }

        @Override
        public void setFillColor(double red, double green, double blue) {
            run(() -> stream.setNonStrokingColor((float) red, (float) green, (float) blue));
        }

        @Override
        public void moveTo(double x, double y) {
            run(() -> stream.moveTo((float) x, (float) y));
        }

        @Override
        public void lineTo(double x, double y) {
            run(() -> stream.lineTo((float) x, (float) y));
        }

        @Override
        public void rectangle(double x, double y, double width, double height) {
            run(() -> stream.addRect((float) x, (float) y, (float) width, (float) height));
        }

        @Override
        public void stroke() {
            run(stream::stroke);
        }

        @Override
        public void fill() {
            run(stream::fill);
        }

        private <T extends Owned> T own(Object handle, Class<T> type) {
            if (!type.isInstance(handle)) {
                throw new IllegalArgumentException("Not a PDFBox " + type.getSimpleName() + ": " + handle);
            }
            T typed = type.cast(handle);
            if (typed.owner() != owner) {
                throw new IllegalArgumentException("The handle belongs to a different document");
            }
            return typed;
        }

        private static Matrix matrix(double a, double b, double c, double d, double e, double f) {
            return new Matrix((float) a, (float) b, (float) c, (float) d, (float) e, (float) f);
        }
    }
}
