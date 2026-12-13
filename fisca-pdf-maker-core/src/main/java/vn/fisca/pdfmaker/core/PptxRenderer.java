package vn.fisca.pdfmaker.core;

import org.apache.poi.sl.draw.DrawPaint;
import org.apache.poi.sl.draw.DrawSimpleShape;
import org.apache.poi.sl.draw.geom.Outline;
import org.apache.poi.sl.draw.geom.PathIf;
import org.apache.poi.sl.usermodel.AutoNumberingScheme;
import org.apache.poi.sl.usermodel.ColorStyle;
import org.apache.poi.sl.usermodel.Insets2D;
import org.apache.poi.sl.usermodel.PaintStyle;
import org.apache.poi.sl.usermodel.StrokeStyle;
import org.apache.poi.sl.usermodel.TableCell;
import org.apache.poi.sl.usermodel.TextParagraph;
import org.apache.poi.sl.usermodel.TextRun;
import org.apache.poi.sl.usermodel.TextShape;
import org.apache.poi.sl.usermodel.VerticalAlignment;
import org.apache.poi.xddf.usermodel.text.XDDFAutoFit;
import org.apache.poi.xddf.usermodel.text.XDDFTextBody;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFDiagram;
import org.apache.poi.xslf.usermodel.XSLFGraphicFrame;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFObjectShape;
import org.apache.poi.xslf.usermodel.XSLFPictureData;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSheet;
import org.apache.poi.xslf.usermodel.XSLFSimpleShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFSlideLayout;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.drawingml.x2006.main.CTNonVisualDrawingProps;
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextParagraphProperties;
import org.openxmlformats.schemas.presentationml.x2006.main.CTPlaceholder;
import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfImage;
import vn.fisca.pdf.backend.TransformMatrix;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Shape;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Renders every visible slide of a PPTX presentation as one PDF page of the
 * slide size.
 *
 * <p>Shapes are drawn back to front: background, master and layout
 * graphics, then the slide's own shape tree. Preset geometries come from
 * POI's outline computation; placeholder, layout, master and theme
 * inheritance is resolved through POI's shape properties.</p>
 */
final class PptxRenderer {

    static final String MISSING_GLYPH_WARNING_CODE =
            "PPTX_MISSING_GLYPHS_REPLACED";
    static final String FONT_SUBSTITUTED_WARNING_CODE =
            "PPTX_FONT_SUBSTITUTED";
    static final String METRIC_COMPATIBLE_FONT_WARNING_CODE =
            "PPTX_METRIC_COMPATIBLE_FONT_SUBSTITUTED";
    static final String CHART_WARNING_CODE =
            "PPTX_CHART_NOT_RENDERED";
    static final String SMARTART_WARNING_CODE =
            "PPTX_SMARTART_DRAWN_FROM_CACHE";
    static final String SMARTART_MISSING_WARNING_CODE =
            "PPTX_SMARTART_NOT_RENDERED";
    static final String OLE_WARNING_CODE =
            "PPTX_OLE_OBJECT_PREVIEW_ONLY";
    static final String GRAPHIC_FRAME_WARNING_CODE =
            "PPTX_GRAPHIC_FRAME_NOT_RENDERED";
    static final String MEDIA_WARNING_CODE =
            "PPTX_MEDIA_NOT_PLAYABLE";
    static final String IMAGE_WARNING_CODE =
            "PPTX_IMAGE_NOT_RENDERED";
    static final String ANIMATION_WARNING_CODE =
            "PPTX_ANIMATION_IGNORED";
    static final String EFFECT_WARNING_CODE =
            "PPTX_EFFECT_IGNORED";
    static final String GRADIENT_WARNING_CODE =
            "PPTX_GRADIENT_FILL_SIMPLIFIED";
    static final String TEXTURE_WARNING_CODE =
            "PPTX_PICTURE_FILL_NOT_RENDERED";
    static final String VERTICAL_TEXT_WARNING_CODE =
            "PPTX_VERTICAL_TEXT_DRAWN_HORIZONTALLY";
    static final String UNKNOWN_SHAPE_WARNING_CODE =
            "PPTX_SHAPE_NOT_RENDERED";
    static final String NO_SLIDES_WARNING_CODE =
            "PPTX_NO_VISIBLE_SLIDES";

    private static final float EMU_PER_POINT = 12700.0f;
    private static final float DEFAULT_FONT_SIZE = 18.0f;
    private static final float SINGLE_LINE_FACTOR = 1.2f;
    private static final float DEFAULT_SLIDE_WIDTH = 720.0f;
    private static final float DEFAULT_SLIDE_HEIGHT = 540.0f;
    private static final String DEFAULT_BULLET = "•";

    private static final String NAMESPACES =
            "declare namespace p='http://schemas.openxmlformats.org/"
                    + "presentationml/2006/main' "
                    + "declare namespace a='http://schemas.openxmlformats.org/"
                    + "drawingml/2006/main' ";

    /**
     * Symbol-font bullet characters mapped to their Unicode look-alikes.
     */
    private static final Map<String, String> SYMBOL_BULLETS = Map.of(
            "§", "▪",
            "l", "●",
            "n", "■",
            "q", "❑",
            "v", "❖",
            "Ø", "➢",
            "ü", "✓",
            "o", "○"
    );

    private final FontLibrary fonts;
    private final PdfBackend backend;

    PptxRenderer(FontLibrary fonts, PdfBackend backend) {
        this.fonts = Objects.requireNonNull(
                fonts,
                "fonts must not be null"
        );
        this.backend = Objects.requireNonNull(
                backend,
                "backend must not be null"
        );
    }

    RenderedPdf render(byte[] content)
            throws ImportException, RenderException {
        XMLSlideShow presentation = OoxmlPackageGuard.open(
                "PPTX",
                content,
                bytes -> new XMLSlideShow(new ByteArrayInputStream(bytes))
        );

        try (presentation; PdfDocumentHandle output = backend.createDocument();
             RenderFontKit fonts = RenderFontKit.load(output, this.fonts)) {
            RenderWarningCollector warnings = new RenderWarningCollector();
            float slideWidth = DEFAULT_SLIDE_WIDTH;
            float slideHeight = DEFAULT_SLIDE_HEIGHT;
            var slideSize = presentation.getCTPresentation().getSldSz();

            if (slideSize != null) {
                slideWidth = slideSize.getCx() / EMU_PER_POINT;
                slideHeight = slideSize.getCy() / EMU_PER_POINT;
            }

            SlidePainter painter = new SlidePainter(output, fonts, warnings);
            int pages = 0;

            for (XSLFSlide slide : presentation.getSlides()) {
                if (slide.isHidden()) {
                    continue;
                }

                PdfCanvas page = output.addPage(slideWidth, slideHeight)
                        .canvas();
                pages++;
                RenderBudget.pageAdded(pages);
                painter.paint(slide, page, slideWidth, slideHeight);
            }

            if (pages == 0) {
                output.addPage(slideWidth, slideHeight);
                pages = 1;
                warnings.add(
                        NO_SLIDES_WARNING_CODE,
                        "Presentation has no visible slide; a blank page "
                                + "was produced",
                        "presentation"
                );
            }

            List<RenderWarning> result = warnings.toList();
            RenderWarning missingGlyphWarning = fonts.missingGlyphWarning(
                    MISSING_GLYPH_WARNING_CODE,
                    "PPTX text"
            );

            if (missingGlyphWarning != null) {
                result.add(missingGlyphWarning);
            }

            result.addAll(fonts.fontSubstitutionWarnings(
                    FONT_SUBSTITUTED_WARNING_CODE,
                    METRIC_COMPATIBLE_FONT_WARNING_CODE,
                    "PPTX text"
            ));

            ByteArrayOutputStream bytes = RenderBudget.outputBuffer();
            output.write(bytes);

            return new RenderedPdf(
                    bytes.toByteArray(),
                    pages,
                    result
            );
        } catch (IOException | RuntimeException exception) {
            throw new RenderException(
                    "Could not render PPTX as PDF",
                    exception
            );
        }
    }

    /**
     * Draws slides into PDF content streams. Coordinates inside a slide are
     * points with a top-left origin, as in PowerPoint; the page transform
     * flips the y axis once and text is flipped back per line.
     */
    private static final class SlidePainter {

        private final PdfDocumentHandle output;
        private final RenderFontKit fonts;
        private final RenderWarningCollector warnings;
        private final Graphics2D measuringGraphics;
        private final Map<String, PdfImage> images = new HashMap<>();
        private final Map<RenderFontResource, Float> ascentShares =
                new HashMap<>();

        private PdfCanvas stream;
        private String slideLabel;

        private SlidePainter(
                PdfDocumentHandle output,
                RenderFontKit fonts,
                RenderWarningCollector warnings
        ) {
            this.output = output;
            this.fonts = fonts;
            this.warnings = warnings;
            this.measuringGraphics = new BufferedImage(
                    1,
                    1,
                    BufferedImage.TYPE_INT_ARGB
            ).createGraphics();
        }

        private void paint(
                XSLFSlide slide,
                PdfCanvas pageStream,
                float width,
                float height
        ) throws IOException {
            stream = pageStream;
            slideLabel = "slide " + slide.getSlideNumber();

            stream.transform(new TransformMatrix(1, 0, 0, -1, 0, height));
            paintBackground(slide, width, height);

            if (slide.getFollowMasterGraphics()) {
                paintMasterGraphics(slide.getSlideLayout());
            }

            if (slide.getXmlObject().isSetTiming()) {
                warnings.add(
                        ANIMATION_WARNING_CODE,
                        "Animations are ignored; every object is drawn "
                                + "in its final position",
                        slideLabel
                );
            }

            for (XSLFShape shape : slide.getShapes()) {
                RenderBudget.checkpoint();
                paintShape(shape);
            }
        }

        private void paintBackground(
                XSLFSlide slide,
                float width,
                float height
        ) throws IOException {
            Color color = Color.WHITE;

            if (slide.getBackground() != null) {
                Color resolved = paintColor(
                        slide.getBackground().getFillStyle().getPaint(),
                        "background"
                );

                if (resolved != null) {
                    color = resolved;
                }
            }

            stream.saveState();
            setFill(color);
            stream.rectangle(0, 0, width, height);
            stream.fill();
            stream.restoreState();
        }

        /**
         * Draws non-placeholder shapes of the master and layout, which
         * PowerPoint shows behind slide content.
         */
        private void paintMasterGraphics(XSLFSlideLayout layout)
                throws IOException {
            if (layout == null) {
                return;
            }

            if (layout.getFollowMasterGraphics()
                    && layout.getSlideMaster() != null) {
                paintSheetGraphics(layout.getSlideMaster());
            }

            paintSheetGraphics(layout);
        }

        private void paintSheetGraphics(XSLFSheet sheet) throws IOException {
            for (XSLFShape shape : sheet.getShapes()) {
                if (!shape.isPlaceholder()) {
                    paintShape(shape);
                }
            }
        }

        private void paintShape(XSLFShape shape) throws IOException {
            if (isHidden(shape)) {
                return;
            }

            if (shape instanceof XSLFGroupShape group) {
                paintGroup(group);
            } else if (shape instanceof XSLFPictureShape picture) {
                paintPicture(picture);
            } else if (shape instanceof XSLFTable table) {
                paintTable(table);
            } else if (shape instanceof XSLFDiagram diagram) {
                paintDiagram(diagram);
            } else if (shape instanceof XSLFObjectShape object) {
                paintObject(object);
            } else if (shape instanceof XSLFGraphicFrame frame) {
                paintGraphicFrame(frame);
            } else if (shape instanceof XSLFSimpleShape simple) {
                paintSimpleShape(simple);
            } else {
                warnings.add(
                        UNKNOWN_SHAPE_WARNING_CODE,
                        "Unsupported slide object is not rendered",
                        location(shape)
                );
            }
        }

        private void paintGroup(XSLFGroupShape group) throws IOException {
            Rectangle2D anchor = group.getAnchor();
            Rectangle2D interior = group.getInteriorAnchor();

            stream.saveState();
            applyRotation(
                    anchor,
                    group.getRotation(),
                    group.getFlipHorizontal(),
                    group.getFlipVertical()
            );

            if (anchor != null && interior != null) {
                float scaleX = interior.getWidth() > 0
                        ? (float) (anchor.getWidth() / interior.getWidth())
                        : 1.0f;
                float scaleY = interior.getHeight() > 0
                        ? (float) (anchor.getHeight() / interior.getHeight())
                        : 1.0f;
                // Applied right to left: interior origin to zero, scale, then to the anchor.
                stream.transform(TransformMatrix.translation(
                                (float) anchor.getX(),
                                (float) anchor.getY())
                        .multiply(TransformMatrix.scale(scaleX, scaleY))
                        .multiply(TransformMatrix.translation(
                                (float) -interior.getX(),
                                (float) -interior.getY())));
            }

            for (XSLFShape child : group.getShapes()) {
                paintShape(child);
            }

            stream.restoreState();
        }

        private void paintSimpleShape(XSLFSimpleShape shape)
                throws IOException {
            inspectEffects(shape);
            Rectangle2D anchor = shape.getAnchor();

            stream.saveState();
            applyRotation(
                    anchor,
                    shape.getRotation(),
                    shape.getFlipHorizontal(),
                    shape.getFlipVertical()
            );
            paintGeometry(shape);
            stream.restoreState();

            if (shape instanceof XSLFTextShape textShape) {
                stream.saveState();
                applyRotation(
                        anchor,
                        shape.getRotation()
                                + (shape.getFlipVertical() ? 180.0 : 0.0),
                        false,
                        false
                );
                paintText(textShape, anchor);
                stream.restoreState();
            }
        }

        private void paintGeometry(XSLFSimpleShape shape) throws IOException {
            Color fill = paintColor(
                    shape.getFillStyle() == null
                            ? null
                            : shape.getFillStyle().getPaint(),
                    location(shape)
            );
            StrokeStyle strokeStyle = shape.getStrokeStyle();
            Color line = strokeStyle == null
                    ? null
                    : paintColor(strokeStyle.getPaint(), location(shape));

            if (fill == null && line == null) {
                return;
            }

            OutlineReader reader = new OutlineReader(shape);
            Collection<Outline> outlines =
                    reader.outlines(measuringGraphics);

            for (Outline outline : outlines) {
                PathIf path = outline.getPath();

                if (path.isFilled() && fill != null) {
                    stream.saveState();
                    setFill(modify(fill, path.getFill()));
                    appendPath(outline.getOutline());
                    if (outline.getOutline().getPathIterator(null)
                            .getWindingRule() == PathIterator.WIND_EVEN_ODD) {
                        stream.fillEvenOdd();
                    } else {
                        stream.fill();
                    }
                    stream.restoreState();
                }

                if (path.isStroked() && line != null) {
                    stream.saveState();
                    setStroke(line, shape.getLineWidth(), reader.stroke(),
                            shape.getLineDash());
                    appendPath(outline.getOutline());
                    stream.stroke();
                    stream.restoreState();
                }
            }

            if (line != null) {
                for (Outline decoration
                        : reader.decorations(measuringGraphics)) {
                    stream.saveState();
                    setFill(line);
                    setStroke(line, shape.getLineWidth(), reader.stroke(),
                            null);
                    appendPath(decoration.getOutline());

                    if (decoration.getPath().isFilled()) {
                        stream.fillAndStroke();
                    } else {
                        stream.stroke();
                    }

                    stream.restoreState();
                }
            }
        }

        private void paintPicture(XSLFPictureShape picture)
                throws IOException {
            inspectEffects(picture);

            if (picture.isVideoFile() || picture.isAudioFile()
                    || xmlContains(picture, "p14:media")) {
                warnings.add(
                        MEDIA_WARNING_CODE,
                        "Audio and video are not embedded; only the "
                                + "poster image is drawn",
                        location(picture)
                );
            }

            Rectangle2D anchor = picture.getAnchor();
            PdfImage image = image(
                    picture.getPictureData(),
                    location(picture)
            );

            stream.saveState();
            applyRotation(
                    anchor,
                    picture.getRotation(),
                    picture.getFlipHorizontal(),
                    picture.getFlipVertical()
            );

            if (image != null && anchor != null) {
                drawCroppedImage(image, anchor, picture.getClipping());
            }

            paintGeometryStrokeOnly(picture);
            stream.restoreState();
        }

        private void paintGeometryStrokeOnly(XSLFSimpleShape shape)
                throws IOException {
            StrokeStyle strokeStyle = shape.getStrokeStyle();
            Color line = strokeStyle == null
                    ? null
                    : paintColor(strokeStyle.getPaint(), location(shape));

            if (line == null || shape.getAnchor() == null) {
                return;
            }

            OutlineReader reader = new OutlineReader(shape);
            setStroke(line, shape.getLineWidth(), reader.stroke(),
                    shape.getLineDash());
            Rectangle2D anchor = shape.getAnchor();
            stream.rectangle(
                    (float) anchor.getX(),
                    (float) anchor.getY(),
                    (float) anchor.getWidth(),
                    (float) anchor.getHeight()
            );
            stream.stroke();
        }

        /**
         * srcRect insets are in thousandths of a percent of the image; the
         * visible part is stretched over the anchor and the rest clipped.
         */
        private void drawCroppedImage(
                PdfImage image,
                Rectangle2D anchor,
                Insets clipping
        ) throws IOException {
            double left = clipping == null ? 0 : clipping.left / 100_000.0;
            double top = clipping == null ? 0 : clipping.top / 100_000.0;
            double right = clipping == null ? 0 : clipping.right / 100_000.0;
            double bottom = clipping == null
                    ? 0
                    : clipping.bottom / 100_000.0;
            double visibleWidth = 1.0 - left - right;
            double visibleHeight = 1.0 - top - bottom;

            if (visibleWidth <= 0 || visibleHeight <= 0) {
                return;
            }

            float fullWidth = (float) (anchor.getWidth() / visibleWidth);
            float fullHeight = (float) (anchor.getHeight() / visibleHeight);
            float fullX = (float) (anchor.getX() - left * fullWidth);
            float fullY = (float) (anchor.getY() - top * fullHeight);

            stream.saveState();
            stream.rectangle(
                    (float) anchor.getX(),
                    (float) anchor.getY(),
                    (float) anchor.getWidth(),
                    (float) anchor.getHeight()
            );
            stream.clip();
            stream.drawImage(image, new TransformMatrix(
                    fullWidth, 0, 0, -fullHeight,
                    fullX, fullY + fullHeight
            ));
            stream.restoreState();
        }

        private PdfImage image(
                XSLFPictureData data,
                String location
        ) {
            if (data == null) {
                warnings.add(
                        IMAGE_WARNING_CODE,
                        "Picture data is missing or linked externally",
                        location
                );
                return null;
            }

            String key = data.getPackagePart().getPartName().getName();

            if (images.containsKey(key)) {
                return images.get(key);
            }

            PdfImage image;

            try {
                image = RenderImages.create(
                        output,
                        data.getData(),
                        data.getFileName()
                );
            } catch (IOException | RuntimeException unsupported) {
                warnings.add(
                        IMAGE_WARNING_CODE,
                        "Picture format is not supported ("
                                + data.getContentType() + ")",
                        location
                );
                image = null;
            }

            images.put(key, image);
            return image;
        }

        private void paintTable(XSLFTable table) throws IOException {
            table.updateCellAnchor();

            for (int row = 0; row < table.getNumberOfRows(); row++) {
                for (int column = 0;
                     column < table.getNumberOfColumns();
                     column++) {
                    XSLFTableCell cell = table.getCell(row, column);

                    if (cell == null || cell.isMerged()
                            || cell.getAnchor() == null) {
                        continue;
                    }

                    Rectangle2D anchor = cell.getAnchor();
                    Color fill = paintColor(
                            cell.getFillPaint(),
                            location(table)
                    );

                    if (fill != null) {
                        stream.saveState();
                        setFill(fill);
                        addRect(anchor);
                        stream.fill();
                        stream.restoreState();
                    }

                    paintText(cell, anchor);
                }
            }

            for (int row = 0; row < table.getNumberOfRows(); row++) {
                for (int column = 0;
                     column < table.getNumberOfColumns();
                     column++) {
                    XSLFTableCell cell = table.getCell(row, column);

                    if (cell != null && !cell.isMerged()
                            && cell.getAnchor() != null) {
                        paintCellBorders(cell);
                    }
                }
            }
        }

        private void paintCellBorders(XSLFTableCell cell) throws IOException {
            Rectangle2D anchor = cell.getAnchor();
            float x1 = (float) anchor.getMinX();
            float x2 = (float) anchor.getMaxX();
            float y1 = (float) anchor.getMinY();
            float y2 = (float) anchor.getMaxY();

            paintCellBorder(cell, TableCell.BorderEdge.top, x1, y1, x2, y1);
            paintCellBorder(cell, TableCell.BorderEdge.bottom, x1, y2, x2, y2);
            paintCellBorder(cell, TableCell.BorderEdge.left, x1, y1, x1, y2);
            paintCellBorder(cell, TableCell.BorderEdge.right, x2, y1, x2, y2);
        }

        private void paintCellBorder(
                XSLFTableCell cell,
                TableCell.BorderEdge edge,
                float x1,
                float y1,
                float x2,
                float y2
        ) throws IOException {
            Double width = cell.getBorderWidth(edge);
            Color color = cell.getBorderColor(edge);

            if (width == null || width <= 0 || color == null) {
                return;
            }

            stream.saveState();
            setStroke(color, width, null, cell.getBorderDash(edge));
            stream.moveTo(x1, y1);
            stream.lineTo(x2, y2);
            stream.stroke();
            stream.restoreState();
        }

        private void paintDiagram(XSLFDiagram diagram) throws IOException {
            XSLFGroupShape drawing = diagram.getGroupShape();

            if (drawing == null) {
                warnings.add(
                        SMARTART_MISSING_WARNING_CODE,
                        "SmartArt has no saved drawing and is not rendered",
                        location(diagram)
                );
                return;
            }

            warnings.add(
                    SMARTART_WARNING_CODE,
                    "SmartArt is drawn from its saved drawing; the "
                            + "diagram layout is not recomputed",
                    location(diagram)
            );
            paintGroup(drawing);
        }

        private void paintObject(XSLFObjectShape object) throws IOException {
            warnings.add(
                    OLE_WARNING_CODE,
                    "Embedded objects are drawn from their preview image "
                            + "only",
                    location(object)
            );

            PdfImage image = image(
                    object.getPictureData(),
                    location(object)
            );

            if (image != null && object.getAnchor() != null) {
                drawCroppedImage(image, object.getAnchor(), null);
            }
        }

        private void paintGraphicFrame(XSLFGraphicFrame frame)
                throws IOException {
            XSLFPictureShape fallback = frame.getFallbackPicture();

            if (frame.hasChart()) {
                warnings.add(
                        CHART_WARNING_CODE,
                        fallback == null
                                ? "Charts are not rendered"
                                : "Charts are drawn from their fallback "
                                + "image only",
                        location(frame)
                );
            } else {
                warnings.add(
                        GRAPHIC_FRAME_WARNING_CODE,
                        "Unsupported graphic frame content is not rendered",
                        location(frame)
                );
            }

            if (fallback != null) {
                paintPicture(fallback);
            }
        }

        private void paintText(XSLFTextShape shape, Rectangle2D anchor)
                throws IOException {
            if (anchor == null || shape.getText().isEmpty()) {
                return;
            }

            if (shape.getTextDirection() != null
                    && shape.getTextDirection()
                    != TextShape.TextDirection.HORIZONTAL) {
                warnings.add(
                        VERTICAL_TEXT_WARNING_CODE,
                        "Vertical or stacked text is drawn horizontally",
                        location(shape)
                );
            }

            Insets2D insets = shape.getInsets();
            float boxX = (float) (anchor.getX() + insets.left);
            float boxY = (float) (anchor.getY() + insets.top);
            float boxWidth = (float) Math.max(
                    1.0,
                    anchor.getWidth() - insets.left - insets.right
            );
            float boxHeight = (float) Math.max(
                    0.0,
                    anchor.getHeight() - insets.top - insets.bottom
            );
            float[] autofit = autofit(shape);
            List<TextLine> lines = new TextLayout(
                    shape,
                    boxWidth,
                    autofit[0],
                    autofit[1]
            ).lines();

            float textHeight = 0;

            for (TextLine line : lines) {
                textHeight += line.spaceBefore() + line.height();
            }

            VerticalAlignment vertical = shape.getVerticalAlignment();
            float y = boxY;

            if (vertical == VerticalAlignment.MIDDLE) {
                y += (boxHeight - textHeight) / 2;
            } else if (vertical == VerticalAlignment.BOTTOM) {
                y += boxHeight - textHeight;
            }

            for (TextLine line : lines) {
                y += line.spaceBefore();
                float baseline = y + line.height() - line.descent();

                if (line.bullet() != null) {
                    drawSegment(line.bullet(), boxX + line.bulletX(),
                            baseline);
                }

                float x = boxX + line.x();

                for (Segment segment : line.segments()) {
                    drawSegment(segment, x, baseline);
                    x += segment.width();
                }

                y += line.height();
            }
        }

        private void drawSegment(Segment segment, float x, float baseline)
                throws IOException {
            if (segment.text().isEmpty()) {
                return;
            }

            Run run = segment.run();
            float shifted = baseline - run.baselineShift();

            if (!segment.text().isBlank()) {
                stream.saveState();
                setFill(run.color());
                stream.beginText();
                stream.setFont(run.font().pdfFont(), run.size());
                stream.setTextMatrix(1, 0, 0, -1, x, shifted);
                stream.showText(segment.text());
                stream.endText();
                stream.restoreState();
            }

            float thickness = Math.max(0.5f, run.size() * 0.05f);

            if (run.underline()) {
                stream.saveState();
                setFill(run.color());
                stream.rectangle(x, shifted + run.size() * 0.1f,
                        segment.width(), thickness);
                stream.fill();
                stream.restoreState();
            }

            if (run.strikethrough()) {
                stream.saveState();
                setFill(run.color());
                stream.rectangle(x, shifted - run.size() * 0.3f,
                        segment.width(), thickness);
                stream.fill();
                stream.restoreState();
            }
        }

        /**
         * Returns the normAutofit font scale and line spacing reduction as
         * fractions.
         */
        private static float[] autofit(XSLFTextShape shape) {
            try {
                XDDFTextBody body = shape.getTextBody();
                XDDFAutoFit fit = body == null
                        || body.getBodyProperties() == null
                        ? null
                        : body.getBodyProperties().getAutoFit();

                if (fit != null) {
                    return new float[]{
                            fit.getFontScale() / 100_000.0f,
                            fit.getLineSpaceReduction() / 100_000.0f
                    };
                }
            } catch (RuntimeException ignored) {
                // Table cells and unusual bodies fall back to no autofit.
            }

            return new float[]{1.0f, 0.0f};
        }

        /**
         * Lays out paragraphs of one text body into positioned lines.
         */
        private final class TextLayout {

            private final XSLFTextShape shape;
            private final float width;
            private final float fontScale;
            private final float lineReduction;
            private final int[] numbering = new int[10];

            private TextLayout(
                    XSLFTextShape shape,
                    float width,
                    float fontScale,
                    float lineReduction
            ) {
                this.shape = shape;
                this.width = width;
                this.fontScale = fontScale;
                this.lineReduction = lineReduction;
            }

            private List<TextLine> lines() throws IOException {
                List<TextLine> lines = new ArrayList<>();
                boolean first = true;

                for (XSLFTextParagraph paragraph
                        : shape.getTextParagraphs()) {
                    layoutParagraph(paragraph, first, lines);
                    first = false;
                }

                return lines;
            }

            private void layoutParagraph(
                    XSLFTextParagraph paragraph,
                    boolean firstParagraph,
                    List<TextLine> lines
            ) throws IOException {
                int level = Math.max(0, Math.min(
                        numbering.length - 1,
                        paragraph.getIndentLevel()
                ));
                List<Run> runs = runs(paragraph);
                float defaultSize = size(paragraph.getDefaultFontSize());
                float firstSize = runs.isEmpty()
                        ? defaultSize
                        : runs.get(0).size();
                float leftMargin = value(paragraph.getLeftMargin());
                float indent = value(paragraph.getIndent());
                boolean hasText = runs.stream()
                        .anyMatch(run -> !run.text().isBlank());

                Segment bullet = null;

                if (hasText) {
                    // A shallower paragraph restarts numbering below it.
                    for (int deeper = level + 1;
                         deeper < numbering.length;
                         deeper++) {
                        numbering[deeper] = 0;
                    }

                    bullet = bullet(paragraph, level, runs.get(0));
                }

                float firstStart = leftMargin + indent;

                if (bullet != null) {
                    firstStart = Math.max(
                            leftMargin,
                            leftMargin + indent + bullet.width()
                    );
                }

                float rightMargin = value(paragraph.getRightMargin());
                float spaceBefore = firstParagraph
                        ? 0
                        : spacing(paragraph.getSpaceBefore(), firstSize);
                float spaceAfter = spacing(
                        paragraph.getSpaceAfter(),
                        firstSize
                );
                Double lineSpacing = paragraph.getLineSpacing();
                boolean wrap = shape.getWordWrap();

                List<List<Segment>> wrapped = wrap(
                        runs,
                        firstStart,
                        leftMargin,
                        rightMargin,
                        wrap
                );

                RenderFontResource regular = fonts.regular();
                float defaultAscent = ascent(regular, defaultSize);
                float defaultDescent = descent(regular, defaultSize);

                for (int index = 0; index < wrapped.size(); index++) {
                    List<Segment> segments = wrapped.get(index);
                    float ascent = 0;
                    float descent = 0;
                    float lineWidth = 0;

                    for (Segment segment : segments) {
                        ascent = Math.max(ascent,
                                ascent(segment.run().font(),
                                        segment.run().size()));
                        descent = Math.max(descent,
                                descent(segment.run().font(),
                                        segment.run().size()));
                        lineWidth += segment.width();
                    }

                    lineWidth -= trailingSpaceWidth(segments);

                    if (ascent == 0) {
                        ascent = defaultAscent;
                        descent = defaultDescent;
                    }

                    float natural = ascent + descent;
                    float height;

                    if (lineSpacing != null && lineSpacing < 0) {
                        height = (float) -lineSpacing;
                        descent = height * descent / natural;
                    } else {
                        float factor = (float) ((lineSpacing == null
                                ? 100.0
                                : lineSpacing) / 100.0
                                * (1.0f - lineReduction));
                        height = natural * factor;
                        descent *= factor;
                    }

                    float start = index == 0 ? firstStart : leftMargin;
                    float available = width - start - rightMargin;
                    float x = switch (alignment(paragraph)) {
                        case CENTER -> start + (available - lineWidth) / 2;
                        case RIGHT -> width - rightMargin - lineWidth;
                        default -> start;
                    };
                    Segment lineBullet = index == 0 ? bullet : null;
                    float bulletX = lineBullet == null
                            ? 0
                            : x - (firstStart - (leftMargin + indent));

                    lines.add(new TextLine(
                            segments,
                            x,
                            index == 0 ? spaceBefore : 0,
                            height,
                            descent,
                            lineBullet,
                            bulletX
                    ));
                }

                if (!lines.isEmpty() && spaceAfter > 0) {
                    TextLine last = lines.remove(lines.size() - 1);
                    lines.add(new TextLine(
                            last.segments(),
                            last.x(),
                            last.spaceBefore(),
                            last.height() + spaceAfter,
                            last.descent() + spaceAfter,
                            last.bullet(),
                            last.bulletX()
                    ));
                }
            }

            private TextParagraph.TextAlign alignment(
                    XSLFTextParagraph paragraph
            ) {
                TextParagraph.TextAlign align = paragraph.getTextAlign();

                if (align == TextParagraph.TextAlign.CENTER
                        || align == TextParagraph.TextAlign.RIGHT) {
                    return align;
                }

                return TextParagraph.TextAlign.LEFT;
            }

            private List<Run> runs(XSLFTextParagraph paragraph) {
                List<Run> runs = new ArrayList<>();

                for (XSLFTextRun textRun : paragraph.getTextRuns()) {
                    String raw = textRun.getRawText();

                    if (raw == null) {
                        continue;
                    }

                    var legacy = vn.fisca.font.vietnamese.VietnameseLegacyFont.detect(textRun.getFontFamily());

                    if (legacy.isPresent()) {
                        raw = legacy.get().toUnicode(raw);
                    }

                    if (textRun.getTextCap() == TextRun.TextCap.ALL) {
                        raw = raw.toUpperCase(Locale.ROOT);
                    }

                    RenderFontResource font = fonts.select(
                            textRun.getFontFamily(),
                            textRun.isBold(),
                            textRun.isItalic()
                    );
                    float size = size(textRun.getFontSize());
                    Color color = paintColor(
                            textRun.getFontColor(),
                            location(shape)
                    );
                    float shift = textRun.isSuperscript()
                            ? size * 0.33f
                            : textRun.isSubscript() ? -size * 0.12f : 0;

                    // Characters the run's font lacks (Chinese, Thai, symbols) are drawn with a fallback font.
                    for (RenderFontKit.Piece piece : fonts.withGlyphFallback(
                            java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC), font)) {
                        runs.add(new Run(
                                piece.text(),
                                piece.font(),
                                size,
                                color == null ? Color.BLACK : color,
                                textRun.isUnderlined(),
                                textRun.isStrikethrough(),
                                shift
                        ));
                    }
                }

                return runs;
            }

            private Segment bullet(
                    XSLFTextParagraph paragraph,
                    int level,
                    Run firstRun
            ) throws IOException {
                if (!bulletEnabled(paragraph, level)) {
                    numbering[level] = 0;
                    return null;
                }

                float runSize = firstRun == null
                        ? size(paragraph.getDefaultFontSize())
                        : firstRun.size();
                Double bulletSize = paragraph.getBulletFontSize();
                float size = bulletSize == null
                        ? runSize
                        : bulletSize < 0
                        ? (float) -bulletSize
                        : (float) (runSize * bulletSize / 100.0);
                Color color = paintColor(
                        paragraph.getBulletFontColor(),
                        location(shape)
                );

                if (color == null) {
                    color = firstRun == null ? Color.BLACK : firstRun.color();
                }

                RenderFontResource font = fonts.regular();
                String text;
                AutoNumberingScheme scheme =
                        paragraph.getAutoNumberingScheme();

                if (scheme != null) {
                    Integer startAt = paragraph.getAutoNumberingStartAt();
                    numbering[level] = numbering[level] == 0
                            ? (startAt == null ? 1 : startAt)
                            : numbering[level] + 1;
                    text = scheme.format(numbering[level]);
                } else {
                    numbering[level] = 0;
                    text = paragraph.getBulletCharacter();

                    if (text == null || text.isEmpty()) {
                        text = DEFAULT_BULLET;
                    }

                    String bulletFont = paragraph.getBulletFont();

                    if (bulletFont != null
                            && (bulletFont.startsWith("Wingdings")
                            || bulletFont.equals("Symbol"))) {
                        text = SYMBOL_BULLETS.getOrDefault(
                                text,
                                DEFAULT_BULLET
                        );
                    }

                    if (!fonts.canEncode(text, font)) {
                        text = DEFAULT_BULLET;
                    }
                }

                text = fonts.printable(RenderFontKit.sanitize(text), font);
                Run run = new Run(text, font, size, color, false, false, 0);

                return new Segment(
                        text,
                        run,
                        font.width(text, size) + size * 0.25f
                );
            }

            /**
             * A bullet is shown when the nearest definition in the
             * inheritance chain is buChar, buAutoNum or buBlip; buNone hides
             * it. POI's isBullet() also accepts a lone buFont, which
             * PowerPoint ignores.
             */
            private boolean bulletEnabled(
                    XSLFTextParagraph paragraph,
                    int level
            ) {
                for (CTTextParagraphProperties properties
                        : paragraphPropertyChain(paragraph, level)) {
                    if (properties.isSetBuNone()) {
                        return false;
                    }

                    if (properties.isSetBuChar()
                            || properties.isSetBuAutoNum()
                            || properties.isSetBuBlip()) {
                        return true;
                    }
                }

                return false;
            }

            private List<CTTextParagraphProperties> paragraphPropertyChain(
                    XSLFTextParagraph paragraph,
                    int level
            ) {
                List<CTTextParagraphProperties> chain = new ArrayList<>();

                if (paragraph.getXmlObject().isSetPPr()) {
                    chain.add(paragraph.getXmlObject().getPPr());
                }

                addListStyle(chain, shape.getXmlObject(), level);

                XmlObject[] placeholder = shape.getXmlObject().selectPath(
                        NAMESPACES + "./*/p:nvPr/p:ph"
                );

                if (placeholder.length > 0
                        && placeholder[0] instanceof CTPlaceholder ph
                        && shape.getSheet() instanceof XSLFSlide slide
                        && slide.getSlideLayout() != null) {
                    XSLFSlideLayout layout = slide.getSlideLayout();
                    XSLFSimpleShape layoutShape = layout.getPlaceholder(ph);

                    if (layoutShape != null) {
                        addListStyle(chain, layoutShape.getXmlObject(), level);
                    }

                    if (layout.getSlideMaster() != null) {
                        XSLFSimpleShape masterShape =
                                layout.getSlideMaster().getPlaceholder(ph);

                        if (masterShape != null) {
                            addListStyle(chain, masterShape.getXmlObject(),
                                    level);
                        }
                    }
                }

                CTTextParagraphProperties master =
                        paragraph.getDefaultMasterStyle();

                if (master != null) {
                    chain.add(master);
                }

                return chain;
            }

            private static void addListStyle(
                    List<CTTextParagraphProperties> chain,
                    XmlObject shapeXml,
                    int level
            ) {
                String levelElement = "a:lvl" + (level + 1) + "pPr";

                for (XmlObject properties : shapeXml.selectPath(
                        NAMESPACES
                                + "./p:txBody/a:lstStyle/" + levelElement
                                + " | ./a:txBody/a:lstStyle/" + levelElement
                )) {
                    if (properties instanceof CTTextParagraphProperties typed) {
                        chain.add(typed);
                    }
                }
            }

            private List<List<Segment>> wrap(
                    List<Run> runs,
                    float firstStart,
                    float leftMargin,
                    float rightMargin,
                    boolean wrap
            ) throws IOException {
                List<List<Segment>> lines = new ArrayList<>();
                List<Segment> current = new ArrayList<>();
                float used = 0;
                float available = width - firstStart - rightMargin;

                for (Run run : runs) {
                    String normalized = run.text()
                            .replace('', '\n')
                            .replace("\t", "    ");
                    String[] hardLines = normalized.split("\n", -1);

                    for (int hard = 0; hard < hardLines.length; hard++) {
                        if (hard > 0) {
                            lines.add(current);
                            current = new ArrayList<>();
                            used = 0;
                            available = width - leftMargin - rightMargin;
                        }

                        String text = fonts.printable(
                                RenderFontKit.sanitize(hardLines[hard]),
                                run.font()
                        );

                        for (String piece : text.split("(?<= )|(?= )")) {
                            if (piece.isEmpty()) {
                                continue;
                            }

                            float pieceWidth = run.font().width(piece, run.size());

                            if (wrap && !piece.isBlank()
                                    && !current.isEmpty()
                                    && used + pieceWidth > available) {
                                lines.add(current);
                                current = new ArrayList<>();
                                used = 0;
                                available = width - leftMargin - rightMargin;
                            }

                            while (wrap && !piece.isBlank()
                                    && pieceWidth > available
                                    && piece.codePointCount(
                                    0, piece.length()) > 1) {
                                int end = fittingPrefix(
                                        piece, run, available);
                                String head = piece.substring(0, end);
                                current.add(new Segment(
                                        head,
                                        run,
                                        run.font().width(head, run.size())
                                ));
                                lines.add(current);
                                current = new ArrayList<>();
                                used = 0;
                                available = width - leftMargin - rightMargin;
                                piece = piece.substring(end);
                                pieceWidth = run.font().width(piece, run.size());
                            }

                            if (piece.isBlank() && current.isEmpty()
                                    && !lines.isEmpty()) {
                                continue;
                            }

                            current.add(new Segment(piece, run, pieceWidth));
                            used += pieceWidth;
                        }
                    }
                }

                lines.add(current);
                return lines;
            }

            private int fittingPrefix(String text, Run run, float available)
                    throws IOException {
                int end = text.offsetByCodePoints(0, 1);

                while (end < text.length()) {
                    int next = text.offsetByCodePoints(end, 1);

                    if (run.font().width(
                            text.substring(0, next), run.size()) > available) {
                        break;
                    }

                    end = next;
                }

                return end;
            }

            private float trailingSpaceWidth(List<Segment> segments) {
                float trailing = 0;

                for (int index = segments.size() - 1; index >= 0; index--) {
                    if (!segments.get(index).text().isBlank()) {
                        break;
                    }

                    trailing += segments.get(index).width();
                }

                return trailing;
            }

            private float size(Double points) {
                return (points == null || points <= 0
                        ? DEFAULT_FONT_SIZE
                        : points.floatValue()) * fontScale;
            }

            /**
             * Positive spacing is a percentage of the line, negative an
             * absolute size in points.
             */
            private float spacing(Double value, float fontSize) {
                if (value == null || value == 0) {
                    return 0;
                }

                return value < 0
                        ? (float) -value
                        : (float) (value / 100.0 * fontSize
                        * SINGLE_LINE_FACTOR);
            }
        }

        private static float value(Double value) {
            return value == null ? 0 : value.floatValue();
        }

        /**
         * PowerPoint's single line is 1.2 times the font size, split between
         * ascent and descent in the font's own ascender/descender ratio.
         */
        private float ascent(RenderFontResource font, float size) {
            return SINGLE_LINE_FACTOR * size * ascentShare(font);
        }

        private float descent(RenderFontResource font, float size) {
            return SINGLE_LINE_FACTOR * size * (1.0f - ascentShare(font));
        }

        private float ascentShare(RenderFontResource font) {
            return ascentShares.computeIfAbsent(font, key -> {
                RenderFontResource.Vertical vertical = key.vertical();
                float ascender = vertical.ascent();
                float descender = Math.abs(vertical.descent());

                return ascender + descender <= 0
                        ? 0.8f
                        : ascender / (ascender + descender);
            });
        }

        private void applyRotation(
                Rectangle2D anchor,
                double rotation,
                boolean flipHorizontal,
                boolean flipVertical
        ) throws IOException {
            if (anchor == null
                    || (rotation % 360 == 0
                    && !flipHorizontal
                    && !flipVertical)) {
                return;
            }

            float centerX = (float) anchor.getCenterX();
            float centerY = (float) anchor.getCenterY();
            // Applied right to left: centre to origin, flip, rotate, back to the centre.
            stream.transform(TransformMatrix.translation(centerX, centerY)
                    .multiply(TransformMatrix.rotation(
                            Math.toRadians(rotation)))
                    .multiply(TransformMatrix.scale(
                            flipHorizontal ? -1 : 1,
                            flipVertical ? -1 : 1))
                    .multiply(TransformMatrix.translation(
                            -centerX, -centerY)));
        }

        /**
         * Resolves a paint to one colour. Gradients use their first stop and
         * picture fills are skipped, both with a warning.
         */
        private Color paintColor(PaintStyle paint, String location) {
            if (paint == null) {
                return null;
            }

            if (paint instanceof PaintStyle.SolidPaint solid) {
                return color(solid.getSolidColor());
            }

            if (paint instanceof PaintStyle.GradientPaint gradient) {
                warnings.add(
                        GRADIENT_WARNING_CODE,
                        "Gradient fills are drawn with their first colour",
                        location
                );
                ColorStyle[] stops = gradient.getGradientColors();
                return stops == null || stops.length == 0
                        ? null
                        : color(stops[0]);
            }

            if (paint instanceof PaintStyle.TexturePaint) {
                warnings.add(
                        TEXTURE_WARNING_CODE,
                        "Picture and texture fills are not rendered",
                        location
                );
            }

            return null;
        }

        private static Color color(ColorStyle style) {
            if (style == null) {
                return null;
            }

            try {
                return DrawPaint.applyColorTransform(style);
            } catch (RuntimeException unresolved) {
                return null;
            }
        }

        private static Color modify(
                Color color,
                PaintStyle.PaintModifier modifier
        ) {
            if (modifier == null) {
                return color;
            }

            return switch (modifier) {
                case DARKEN -> scale(color, 0.6f);
                case DARKEN_LESS -> scale(color, 0.8f);
                case LIGHTEN -> mixWhite(color, 0.4f);
                case LIGHTEN_LESS -> mixWhite(color, 0.2f);
                default -> color;
            };
        }

        private static Color scale(Color color, float factor) {
            return new Color(
                    Math.round(color.getRed() * factor),
                    Math.round(color.getGreen() * factor),
                    Math.round(color.getBlue() * factor),
                    color.getAlpha()
            );
        }

        private static Color mixWhite(Color color, float amount) {
            return new Color(
                    Math.round(color.getRed() + (255 - color.getRed()) * amount),
                    Math.round(color.getGreen()
                            + (255 - color.getGreen()) * amount),
                    Math.round(color.getBlue()
                            + (255 - color.getBlue()) * amount),
                    color.getAlpha()
            );
        }

        private void setFill(Color color) throws IOException {
            stream.setFillColor(
                    color.getRed() / 255.0f,
                    color.getGreen() / 255.0f,
                    color.getBlue() / 255.0f
            );

            if (color.getAlpha() < 255) {
                stream.setFillAlpha(color.getAlpha() / 255.0f);
            }
        }

        private void setStroke(
                Color color,
                double width,
                BasicStroke stroke,
                StrokeStyle.LineDash dash
        ) throws IOException {
            float lineWidth = (float) Math.max(0.25, width);
            stream.setStrokeColor(
                    color.getRed() / 255.0f,
                    color.getGreen() / 255.0f,
                    color.getBlue() / 255.0f
            );

            if (color.getAlpha() < 255) {
                stream.setStrokeAlpha(color.getAlpha() / 255.0f);
            }

            stream.setLineWidth(lineWidth);

            if (stroke != null) {
                stream.setLineCap(stroke.getEndCap());
                stream.setLineJoin(stroke.getLineJoin());
            }

            if (dash != null && dash != StrokeStyle.LineDash.SOLID
                    && dash.pattern != null) {
                double[] pattern = new double[dash.pattern.length];

                for (int index = 0; index < pattern.length; index++) {
                    pattern[index] = dash.pattern[index] * lineWidth;
                }

                stream.setLineDash(pattern, 0);
            }
        }

        private void appendPath(Shape shape) throws IOException {
            PathIterator iterator = shape.getPathIterator(null);
            double[] points = new double[6];
            double lastX = 0;
            double lastY = 0;

            while (!iterator.isDone()) {
                switch (iterator.currentSegment(points)) {
                    case PathIterator.SEG_MOVETO -> {
                        stream.moveTo((float) points[0], (float) points[1]);
                        lastX = points[0];
                        lastY = points[1];
                    }
                    case PathIterator.SEG_LINETO -> {
                        stream.lineTo((float) points[0], (float) points[1]);
                        lastX = points[0];
                        lastY = points[1];
                    }
                    case PathIterator.SEG_QUADTO -> {
                        double c1x = lastX + 2.0 / 3.0 * (points[0] - lastX);
                        double c1y = lastY + 2.0 / 3.0 * (points[1] - lastY);
                        double c2x = points[2]
                                + 2.0 / 3.0 * (points[0] - points[2]);
                        double c2y = points[3]
                                + 2.0 / 3.0 * (points[1] - points[3]);
                        stream.curveTo(
                                (float) c1x, (float) c1y,
                                (float) c2x, (float) c2y,
                                (float) points[2], (float) points[3]
                        );
                        lastX = points[2];
                        lastY = points[3];
                    }
                    case PathIterator.SEG_CUBICTO -> {
                        stream.curveTo(
                                (float) points[0], (float) points[1],
                                (float) points[2], (float) points[3],
                                (float) points[4], (float) points[5]
                        );
                        lastX = points[4];
                        lastY = points[5];
                    }
                    case PathIterator.SEG_CLOSE -> stream.closePath();
                    default -> {
                        // PathIterator defines no other segment types.
                    }
                }

                iterator.next();
            }
        }

        private void addRect(Rectangle2D rectangle) throws IOException {
            stream.rectangle(
                    (float) rectangle.getX(),
                    (float) rectangle.getY(),
                    (float) rectangle.getWidth(),
                    (float) rectangle.getHeight()
            );
        }

        private void inspectEffects(XSLFShape shape) {
            XmlObject[] effects = shape.getXmlObject().selectPath(
                    NAMESPACES
                            + "./p:spPr/a:effectLst/* | ./p:spPr/a:effectDag"
                            + " | ./p:spPr/a:scene3d | ./p:spPr/a:sp3d"
            );

            if (effects.length > 0) {
                warnings.add(
                        EFFECT_WARNING_CODE,
                        "Shadow, glow, reflection and 3-D effects are "
                                + "ignored",
                        location(shape)
                );
            }
        }

        private static boolean isHidden(XSLFShape shape) {
            XmlObject[] properties = shape.getXmlObject().selectPath(
                    NAMESPACES + "./*/p:cNvPr"
            );

            return properties.length > 0
                    && properties[0] instanceof CTNonVisualDrawingProps
                    drawingProperties
                    && drawingProperties.getHidden();
        }

        private static boolean xmlContains(XSLFShape shape, String text) {
            return shape.getXmlObject().xmlText().contains(text);
        }

        private String location(XSLFShape shape) {
            if (shape instanceof XSLFTableCell) {
                return slideLabel + " table cell";
            }

            String name;

            try {
                name = shape.getShapeName();

                if (name == null || name.isBlank()) {
                    name = String.valueOf(shape.getShapeId());
                }
            } catch (RuntimeException withoutProperties) {
                name = shape.getClass().getSimpleName();
            }

            return slideLabel + " shape '" + name + "'";
        }
    }

    /**
     * Exposes POI's preset geometry outlines, stroke and line-end
     * decorations without rendering through Java2D.
     */
    private static final class OutlineReader extends DrawSimpleShape {

        private OutlineReader(XSLFSimpleShape shape) {
            super(shape);
        }

        private Collection<Outline> outlines(Graphics2D graphics) {
            return computeOutlines(graphics);
        }

        private BasicStroke stroke() {
            return getStroke();
        }

        private List<Outline> decorations(Graphics2D graphics) {
            List<Outline> decorations = new ArrayList<>();
            BasicStroke stroke = getStroke();
            Outline head = getHeadDecoration(
                    graphics,
                    getShape().getLineDecoration(),
                    stroke
            );
            Outline tail = getTailDecoration(
                    graphics,
                    getShape().getLineDecoration(),
                    stroke
            );

            if (head != null) {
                decorations.add(head);
            }

            if (tail != null) {
                decorations.add(tail);
            }

            return decorations;
        }
    }

    private record Run(
            String text,
            RenderFontResource font,
            float size,
            Color color,
            boolean underline,
            boolean strikethrough,
            float baselineShift
    ) {
    }

    private record Segment(String text, Run run, float width) {
    }

    private record TextLine(
            List<Segment> segments,
            float x,
            float spaceBefore,
            float height,
            float descent,
            Segment bullet,
            float bulletX
    ) {
    }
}
