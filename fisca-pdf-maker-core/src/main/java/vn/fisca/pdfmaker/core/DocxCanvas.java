package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Drawing operations shared by DOCX layout pieces. Coordinates are PDF user
 * space: y grows upwards.
 */
final class DocxCanvas {

    /** Slack for a leader character that lands on the grid or ends on the tab stop. */
    private static final float LEADER_EPSILON = 0.05f;

    private final PDDocument document;
    private final DocxBlockLayouter blocks;
    private final DocxParagraphLayouter text;
    /**
     * Images already embedded, by content: POI hands out a fresh copy of the
     * picture bytes on every call, so a header watermark keyed by array
     * identity was decoded and embedded again on every page.
     */
    private final Map<ByteBuffer, PDImageXObject> images;
    private PDPageContentStream stream;
    private DocxParagraphLayouter.FieldValues fields = DocxParagraphLayouter.FieldValues.PLACEHOLDER;

    DocxCanvas(PDDocument document, DocxBlockLayouter blocks) {
        this.document = document;
        this.blocks = blocks;
        this.text = blocks.paragraphs();
        this.images = new HashMap<>();
    }

    void begin(PDPageContentStream pageStream, DocxParagraphLayouter.FieldValues pageFields) {
        stream = pageStream;
        fields = pageFields;
    }

    DocxParagraphLayouter.FieldValues fields() {
        return fields;
    }

    void fillRect(float x, float y, float width, float height, int[] rgb) throws IOException {
        if (width <= 0.0f || height <= 0.0f || rgb == null) {
            return;
        }

        stream.setNonStrokingColor(rgb[0] / 255.0f, rgb[1] / 255.0f, rgb[2] / 255.0f);
        stream.addRect(x, y, width, height);
        stream.fill();
    }

    void drawPicture(DocxInlineCollector.DocxPicture picture, float x, float y, float width, float height)
            throws IOException {
        ByteBuffer key = ByteBuffer.wrap(picture.bytes());
        PDImageXObject image = images.get(key);

        if (image == null) {
            image = PdfImages.create(document, picture.bytes(), picture.fileName());
            images.put(key, image);
        }

        stream.drawImage(image, x, y, width, height);
    }

    /**
     * Draws a picture turned clockwise by {@code degrees} around the centre
     * of its unrotated box, as Word rotates floating shapes.
     */
    void drawPicture(DocxInlineCollector.DocxPicture picture, float x, float y, float width, float height,
                     float degrees) throws IOException {
        if (Math.abs(degrees) < 0.01f) {
            drawPicture(picture, x, y, width, height);
            return;
        }

        stream.saveGraphicsState();
        Matrix transform = Matrix.getTranslateInstance(x + width / 2.0f, y + height / 2.0f);
        transform.concatenate(Matrix.getRotateInstance(Math.toRadians(-degrees), 0.0f, 0.0f));
        stream.transform(transform);
        drawPicture(picture, -width / 2.0f, -height / 2.0f, width, height);
        stream.restoreGraphicsState();
    }

    /**
     * Draws a floating picture or shape inside a frame given in PDF
     * coordinates ({@code frameTop} above {@code frameBottom}). Offsets are
     * measured from the frame's left and top edges.
     */
    void drawAnchor(
            DocxInlineCollector.DocxAnchor anchor,
            float frameLeft,
            float frameRight,
            float frameTop,
            float frameBottom
    ) throws IOException {
        float[] size = anchor.shape() != null
                ? new float[]{anchor.shape().width(), anchor.shape().height()}
                : text.pictureSize(anchor.picture());
        float boxWidth = anchor.frameWidth() > 0.0f ? anchor.frameWidth() : size[0];
        float boxHeight = anchor.frameHeight() > 0.0f ? anchor.frameHeight() : size[1];
        DocxInlineCollector.AnchorPosition horizontal = anchor.horizontal();
        DocxInlineCollector.AnchorPosition vertical = anchor.vertical();

        float left = horizontal.align() == null
                ? frameLeft + horizontal.offset()
                : switch (horizontal.align()) {
                    case "right", "outside" -> frameRight - boxWidth;
                    case "center" -> frameLeft + (frameRight - frameLeft - boxWidth) / 2.0f;
                    default -> frameLeft;
                };
        float top = vertical.align() == null
                ? frameTop - vertical.offset()
                : switch (vertical.align()) {
                    case "bottom", "outside" -> frameBottom + boxHeight;
                    case "center" -> frameTop - (frameTop - frameBottom - boxHeight) / 2.0f;
                    default -> frameTop;
                };

        left += anchor.dx();
        top -= anchor.dy();

        if (anchor.shape() == null) {
            drawPicture(anchor.picture(), left, top - size[1], size[0], size[1], anchor.rotation());
            return;
        }

        drawShape(anchor.shape(), left, top - size[1], anchor.rotation());

        if (anchor.shape().text() != null) {
            drawTextBox(anchor, left, top);
        }
    }

    /**
     * Lays out and draws the content of a text box inside its shape. The
     * content is laid out at draw time because a text box does not paginate:
     * it stays whole wherever its anchor puts it.
     */
    private void drawTextBox(DocxInlineCollector.DocxAnchor anchor, float left, float top) throws IOException {
        DocxShapeReader.DocxShape shape = anchor.shape();
        DocxShapeReader.ShapeText content = shape.text();
        float width = shape.width() - content.left() - content.right();

        if (width <= 0.0f || anchor.owner() == null) {
            return;
        }

        List<DocxBlockLayouter.Piece> pieces = blocks.layout(
                DocxBlockLayouter.blocksOf(content.content(), anchor.owner()),
                width,
                null,
                fields,
                false
        );

        float height = 0.0f;

        for (DocxBlockLayouter.Piece piece : pieces) {
            height += piece.height();
        }

        float free = shape.height() - content.top() - content.bottom() - height;
        float offset = free <= 0.0f ? 0.0f : switch (content.anchor()) {
            case "ctr" -> free / 2.0f;
            case "b" -> free;
            default -> 0.0f;
        };

        boolean rotated = Math.abs(anchor.rotation()) >= 0.01f;

        if (rotated) {
            stream.saveGraphicsState();
            float centreX = left + shape.width() / 2.0f;
            float centreY = top - shape.height() / 2.0f;
            Matrix transform = Matrix.getTranslateInstance(centreX, centreY);
            transform.concatenate(Matrix.getRotateInstance(Math.toRadians(-anchor.rotation()), 0.0f, 0.0f));
            transform.concatenate(Matrix.getTranslateInstance(-centreX, -centreY));
            stream.transform(transform);
        }

        float cursor = top - content.top() - offset;

        for (DocxBlockLayouter.Piece piece : pieces) {
            piece.draw(this, left + content.left(), cursor);
            cursor -= piece.height();
        }

        if (rotated) {
            stream.restoreGraphicsState();
        }
    }

    /** Draws a shape whose unrotated box has its lower-left corner at (x, y). */
    void drawShape(DocxShapeReader.DocxShape shape, float x, float y, float degrees) throws IOException {
        float width = shape.width();
        float height = shape.height();
        boolean stroke = shape.stroke() != null && shape.strokeWidth() > 0.0f;
        boolean fill = shape.fill() != null && shape.geometry() != DocxShapeReader.Geometry.LINE;

        if (!stroke && !fill) {
            return;
        }

        stream.saveGraphicsState();
        Matrix transform = Matrix.getTranslateInstance(x + width / 2.0f, y + height / 2.0f);

        if (Math.abs(degrees) >= 0.01f) {
            transform.concatenate(Matrix.getRotateInstance(Math.toRadians(-degrees), 0.0f, 0.0f));
        }

        stream.transform(transform);
        float left = -width / 2.0f;
        float bottom = -height / 2.0f;

        switch (shape.geometry()) {
            case LINE -> {
                // Unflipped lines run from the top-left to the bottom-right corner.
                boolean rising = shape.flipHorizontal() != shape.flipVertical();
                stream.moveTo(left, rising ? bottom : bottom + height);
                stream.lineTo(left + width, rising ? bottom + height : bottom);
            }
            case RECT -> stream.addRect(left, bottom, width, height);
            case ROUND_RECT -> roundedRectangle(left, bottom, width, height, Math.min(width, height) / 6.0f);
            case ELLIPSE -> ellipse(left, bottom, width, height);
        }

        if (stroke) {
            stream.setStrokingColor(shape.stroke()[0] / 255.0f, shape.stroke()[1] / 255.0f,
                    shape.stroke()[2] / 255.0f);
            stream.setLineWidth(shape.strokeWidth());
        }

        if (fill) {
            stream.setNonStrokingColor(shape.fill()[0] / 255.0f, shape.fill()[1] / 255.0f,
                    shape.fill()[2] / 255.0f);
        }

        if (stroke && fill) {
            stream.fillAndStroke();
        } else if (fill) {
            stream.fill();
        } else {
            stream.stroke();
        }

        stream.restoreGraphicsState();
    }

    /** Bezier handle length for a quarter circle. */
    private static final float KAPPA = 0.5522848f;

    private void ellipse(float x, float y, float width, float height) throws IOException {
        float rx = width / 2.0f;
        float ry = height / 2.0f;
        float cx = x + rx;
        float cy = y + ry;
        stream.moveTo(cx + rx, cy);
        stream.curveTo(cx + rx, cy + ry * KAPPA, cx + rx * KAPPA, cy + ry, cx, cy + ry);
        stream.curveTo(cx - rx * KAPPA, cy + ry, cx - rx, cy + ry * KAPPA, cx - rx, cy);
        stream.curveTo(cx - rx, cy - ry * KAPPA, cx - rx * KAPPA, cy - ry, cx, cy - ry);
        stream.curveTo(cx + rx * KAPPA, cy - ry, cx + rx, cy - ry * KAPPA, cx + rx, cy);
        stream.closePath();
    }

    private void roundedRectangle(float x, float y, float width, float height, float radius) throws IOException {
        float handle = radius * (1.0f - KAPPA);
        float right = x + width;
        float top = y + height;
        stream.moveTo(x + radius, y);
        stream.lineTo(right - radius, y);
        stream.curveTo(right - handle, y, right, y + handle, right, y + radius);
        stream.lineTo(right, top - radius);
        stream.curveTo(right, top - handle, right - handle, top, right - radius, top);
        stream.lineTo(x + radius, top);
        stream.curveTo(x + handle, top, x, top - handle, x, top - radius);
        stream.lineTo(x, y + radius);
        stream.curveTo(x, y + handle, x + handle, y, x + radius, y);
        stream.closePath();
    }

    /**
     * Draws a FORMCHECKBOX as Word does: a thin square slightly larger than
     * the cap height sitting a little below the baseline, crossed when checked.
     */
    private void drawCheckBox(boolean checked, float x, float baseline, float size, int[] color)
            throws IOException {
        float side = size * 0.9f;
        float left = x + size * 0.05f;
        float bottom = baseline - size * 0.12f;
        float stroke = Math.max(0.25f, size * 0.045f);

        stream.setStrokingColor(color[0] / 255.0f, color[1] / 255.0f, color[2] / 255.0f);
        stream.setLineWidth(stroke);
        stream.addRect(left + stroke / 2.0f, bottom + stroke / 2.0f, side - stroke, side - stroke);
        stream.stroke();

        if (checked) {
            float inset = stroke * 1.5f;
            stream.moveTo(left + inset, bottom + inset);
            stream.lineTo(left + side - inset, bottom + side - inset);
            stream.moveTo(left + inset, bottom + side - inset);
            stream.lineTo(left + side - inset, bottom + inset);
            stream.stroke();
        }
    }

    /**
     * Draws a run of glyphs with its highlight, underline and strikethrough.
     */
    void drawGlyphs(DocxParagraphLayouter.Glyphs glyphs, float x, float baseline) throws IOException {
        DocxRunStyleResolver.ResolvedRunStyle style = glyphs.style();
        String value = glyphs.text();
        float width = glyphs.width();

        if (glyphs.field() != null) {
            value = Integer.toString(glyphs.field().totalPages() ? fields.pageCount() : fields.pageNumber());
            value = text.printable(value, style);
            width = text.width(value, style);
        }

        DocxFontMetrics.Metrics metrics = style.metrics();
        float size = style.glyphSize();
        float y = baseline + style.baselineShift();
        int[] color = {style.red(), style.green(), style.blue()};
        float textX = x;

        if (glyphs.leader() != null) {
            /*
             * Word puts leader characters on a grid of their own advance
             * counted from the page edge, and only whole characters that end
             * by the tab stop: measured on gxn-hkd.docx, the dots of three
             * tabs start at 132, 246 and 345pt (3pt dots at 12pt).
             */
            String leader = text.printable(glyphs.leader(), style);
            float step = text.width(leader, style) + style.characterSpacing();
            value = "";

            if (step > 0.0f) {
                float first = (float) Math.ceil((x - LEADER_EPSILON) / step) * step;
                int count = (int) Math.floor((x + width - first + LEADER_EPSILON) / step);
                value = count > 0 ? leader.repeat(count) : "";
                textX = first;
            }
        }

        if (glyphs.checkBox() != null) {
            drawCheckBox(glyphs.checkBox().checked(), x, y, size, color);
        }

        if (style.highlight() != null) {
            fillRect(x, baseline - metrics.descent() * style.fontSize(), width,
                    (metrics.ascent() + metrics.descent()) * style.fontSize(), style.highlight());
        }

        if (!value.isEmpty()) {
            PDType0Font font = text.font(style);
            stream.beginText();
            stream.setFont(font, size);
            stream.setNonStrokingColor(color[0] / 255.0f, color[1] / 255.0f, color[2] / 255.0f);

            if (style.characterSpacing() != 0.0f) {
                stream.setCharacterSpacing(style.characterSpacing());
            }

            stream.newLineAtOffset(textX, y);
            stream.showText(value);

            if (style.characterSpacing() != 0.0f) {
                stream.setCharacterSpacing(0.0f);
            }

            stream.endText();
        }

        float thickness = Math.max(0.25f, metrics.underlineThickness() * size);

        if (style.underline() != DocxRunStyleResolver.Underline.NONE
                && !(style.underline() == DocxRunStyleResolver.Underline.WORDS && glyphs.spacesOnly())) {
            float lineThickness = style.underline() == DocxRunStyleResolver.Underline.THICK
                    ? thickness * 2.0f
                    : thickness;
            float top = y - metrics.underlineOffset() * size;
            fillRect(x, top - lineThickness, width, lineThickness, color);

            if (style.underline() == DocxRunStyleResolver.Underline.DOUBLE) {
                fillRect(x, top - lineThickness * 3.0f, width, lineThickness, color);
            }
        }

        if (style.strike() || style.doubleStrike()) {
            float middle = y + size * 0.27f;
            fillRect(x, middle - thickness / 2.0f, width, thickness, color);

            if (style.doubleStrike()) {
                fillRect(x, middle + thickness * 1.5f, width, thickness, color);
            }
        }
    }
}
