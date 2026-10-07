package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.writer.ContentStreamBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Draws new content for one page. It is a thin, checked layer over the writer's {@link ContentStreamBuilder} (the same
 * operators the Fisca backend uses) that also registers fonts, images and transparency states in the page's resources
 * under collision-free names.
 *
 * <p>Isolation: the stream is wrapped in its own {@code q ... Q}, and a {@code restoreState} without a matching
 * {@code saveState} is refused, so nothing drawn here can leak into the original content or into other overlays. The
 * coordinate system is {@link PdfCoordinateSpace#RAW} or {@link PdfCoordinateSpace#VISUAL}. A canvas is only valid
 * inside the callback that received it.
 */
public final class PdfOverlayCanvas {

    private final PdfPageEditor editor;
    private final PdfCoordinateSpace space;
    private final ContentStreamBuilder content = new ContentStreamBuilder();
    private final List<PdfOverlayFont> fontStack = new ArrayList<>();
    private int userDepth;
    private boolean finished;

    PdfOverlayCanvas(PdfPageEditor editor, PdfCoordinateSpace space) {
        this.editor = editor;
        this.space = space;
        content.saveState();
        if (space == PdfCoordinateSpace.VISUAL) {
            double[] m = editor.geometry().visualToRaw();
            content.transform(m[0], m[1], m[2], m[3], m[4], m[5]);
        }
        fontStack.add(null);
    }

    public PdfPageGeometry geometry() {
        return editor.geometry();
    }

    /** Width of the drawing area: the visible width (VISUAL) or the MediaBox width (RAW). */
    public double width() {
        return space == PdfCoordinateSpace.VISUAL ? editor.geometry().visibleWidth() : editor.geometry().mediaBox().width();
    }

    public double height() {
        return space == PdfCoordinateSpace.VISUAL ? editor.geometry().visibleHeight() : editor.geometry().mediaBox().height();
    }

    public PdfCoordinateSpace space() {
        return space;
    }

    public void saveState() {
        open();
        userDepth++;
        content.saveState();
        fontStack.add(current());
    }

    public void restoreState() {
        open();
        if (userDepth == 0) {
            throw new IllegalStateException("restoreState without a matching saveState");
        }
        userDepth--;
        content.restoreState();
        fontStack.remove(fontStack.size() - 1);
    }

    public void transform(double a, double b, double c, double d, double e, double f) {
        open();
        finite(a, b, c, d, e, f);
        content.transform(a, b, c, d, e, f);
    }

    public void setFillColor(PdfColor color) {
        open();
        content.setFillRgb(color.red(), color.green(), color.blue());
    }

    public void setStrokeColor(PdfColor color) {
        open();
        content.setStrokeRgb(color.red(), color.green(), color.blue());
    }

    public void setLineWidth(double width) {
        open();
        finite(width);
        if (width < 0) {
            throw new IllegalArgumentException("Line width must be >= 0: " + width);
        }
        content.setLineWidth(width);
    }

    /** Constant alpha of fills (/ca) for what follows, within the current graphics state; needs PDF 1.4. */
    public void setFillAlpha(double alpha) {
        open();
        content.setGraphicsState(editor.graphicsStateName(true, alpha));
    }

    /** Constant alpha of strokes (/CA). */
    public void setStrokeAlpha(double alpha) {
        open();
        content.setGraphicsState(editor.graphicsStateName(false, alpha));
    }

    public void moveTo(double x, double y) {
        open();
        finite(x, y);
        content.moveTo(x, y);
    }

    public void lineTo(double x, double y) {
        open();
        finite(x, y);
        content.lineTo(x, y);
    }

    public void curveTo(double x1, double y1, double x2, double y2, double x3, double y3) {
        open();
        finite(x1, y1, x2, y2, x3, y3);
        content.curveTo(x1, y1, x2, y2, x3, y3);
    }

    public void closePath() {
        open();
        content.closePath();
    }

    public void rectangle(double x, double y, double width, double height) {
        open();
        finite(x, y, width, height);
        content.rectangle(x, y, width, height);
    }

    public void fill() {
        open();
        content.fill();
    }

    public void stroke() {
        open();
        content.stroke();
    }

    public void fillAndStroke() {
        open();
        content.fillAndStroke();
    }

    public void clip() {
        open();
        content.clip();
    }

    public void beginText() {
        open();
        content.beginText();
    }

    public void endText() {
        open();
        content.endText();
    }

    public void setFont(PdfOverlayFont font, double size) {
        open();
        Objects.requireNonNull(font, "font");
        finite(size);
        if (!(size > 0)) {
            throw new IllegalArgumentException("Font size must be positive: " + size);
        }
        PdfOverlayFont canonical = editor.canonicalFont(font);
        PdfName name = editor.fontName(canonical);
        content.setFont(name, size);
        fontStack.set(fontStack.size() - 1, canonical);
    }

    public void setCharacterSpacing(double spacing) {
        open();
        finite(spacing);
        content.setCharacterSpacing(spacing);
    }

    public void moveText(double x, double y) {
        open();
        finite(x, y);
        content.moveText(x, y);
    }

    public void setTextMatrix(double a, double b, double c, double d, double e, double f) {
        open();
        finite(a, b, c, d, e, f);
        content.setTextMatrix(a, b, c, d, e, f);
    }

    /** Shows {@code text} in the current font; standard fonts take Latin-1 text, TrueType fonts any text they cover. */
    public void showText(String text) {
        open();
        Objects.requireNonNull(text, "text");
        PdfOverlayFont font = current();
        if (font == null) {
            throw new IllegalStateException("showText needs setFont first");
        }
        editor.checkTextLength(text.length());
        if (font.isEmbedded()) {
            content.showEncoded(font.trueTypeFont().encode(text));
        } else {
            content.showText(PdfString.ofBytes(PdfOverlayFont.winAnsi(text)));
        }
    }

    /** Paints {@code image} scaled into the rectangle {@code (x, y, width, height)}. */
    public void drawImage(PdfOverlayImage image, double x, double y, double width, double height) {
        open();
        Objects.requireNonNull(image, "image");
        finite(x, y, width, height);
        if (!(width > 0) || !(height > 0)) {
            throw new IllegalArgumentException("Image size must be positive: " + width + "x" + height);
        }
        PdfName name = editor.imageName(image);
        content.saveState().transform(width, 0, 0, height, x, y).paintXObject(name).restoreState();
    }

    byte[] finish() {
        open();
        finished = true;
        if (userDepth != 0) {
            throw new IllegalStateException("The overlay ends with " + userDepth + " unrestored graphics state(s)");
        }
        content.restoreState();
        return content.toByteArray();
    }

    private PdfOverlayFont current() {
        return fontStack.get(fontStack.size() - 1);
    }

    private void open() {
        if (finished) {
            throw new IllegalStateException("The canvas is only valid inside its callback");
        }
    }

    private static void finite(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Coordinates and sizes must be finite: " + value);
            }
        }
    }
}
