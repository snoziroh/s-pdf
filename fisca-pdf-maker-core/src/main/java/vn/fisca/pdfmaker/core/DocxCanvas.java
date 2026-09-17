package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Drawing operations shared by DOCX layout pieces. Coordinates are PDF user
 * space: y grows upwards.
 */
final class DocxCanvas {

    private final PDDocument document;
    private final DocxParagraphLayouter text;
    private final Map<byte[], PDImageXObject> images;
    private PDPageContentStream stream;
    private DocxParagraphLayouter.FieldValues fields = DocxParagraphLayouter.FieldValues.PLACEHOLDER;

    DocxCanvas(PDDocument document, DocxParagraphLayouter text) {
        this.document = document;
        this.text = text;
        this.images = new IdentityHashMap<>();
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
        PDImageXObject image = images.get(picture.bytes());

        if (image == null) {
            image = PDImageXObject.createFromByteArray(document, picture.bytes(), picture.fileName());
            images.put(picture.bytes(), image);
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

            stream.newLineAtOffset(x, y);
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
