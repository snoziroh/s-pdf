package vn.fisca.pdfmaker.core;

import org.apache.poi.sl.usermodel.AutoNumberingScheme;
import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.sl.usermodel.StrokeStyle;
import org.apache.poi.sl.usermodel.TextParagraph;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFConnectorShape;
import org.apache.poi.xslf.usermodel.XSLFFreeformShape;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableRow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.openxmlformats.schemas.presentationml.x2006.main.CTPicture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Small presentations, one per slide feature the backend migration has to keep, built with POI only. The files in
 * {@code fixtures/backend-baseline/pptx} were written from these builders and rendered by the renderer that drew
 * straight through PDFBox; the committed files, not these builders, are the oracle input.
 */
final class PptxBackendFixtures {

    private PptxBackendFixtures() {
    }

    /** Fixture name to builder, in a stable order. */
    static Map<String, Consumer<XMLSlideShow>> all() {
        Map<String, Consumer<XMLSlideShow>> all = new LinkedHashMap<>();
        all.put("pptx-simple", PptxBackendFixtures::simple);
        all.put("pptx-vietnamese", PptxBackendFixtures::vietnamese);
        all.put("pptx-fonts", PptxBackendFixtures::fonts);
        all.put("pptx-shapes", PptxBackendFixtures::shapes);
        all.put("pptx-lines", PptxBackendFixtures::lines);
        all.put("pptx-opacity", PptxBackendFixtures::opacity);
        all.put("pptx-transform", PptxBackendFixtures::transform);
        all.put("pptx-groups", PptxBackendFixtures::groups);
        all.put("pptx-images", PptxBackendFixtures::images);
        all.put("pptx-background", PptxBackendFixtures::background);
        all.put("pptx-multislide", PptxBackendFixtures::multislide);
        all.put("pptx-table", PptxBackendFixtures::table);
        all.put("pptx-bullets", PptxBackendFixtures::bullets);
        all.put("pptx-overlap", PptxBackendFixtures::overlap);
        all.put("pptx-stress", PptxBackendFixtures::stress);
        all.put("pptx-4x3", PptxBackendFixtures::fourByThree);
        return all;
    }

    static byte[] bytes(Consumer<XMLSlideShow> author) {
        try (XMLSlideShow presentation = new XMLSlideShow(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            author.accept(presentation);
            presentation.write(bytes);
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    static void simple(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        text(slide, 40, 40, 600, 60, "Fisca PDF maker", 32, Color.BLACK);
        XSLFTextBox body = text(slide, 40, 120, 400, 160,
                "A paragraph of plain text that is long enough to wrap onto a second line inside the box.", 18,
                Color.DARK_GRAY);
        XSLFTextParagraph second = body.addNewTextParagraph();
        second.addNewTextRun().setText("Second paragraph.");
        XSLFTextBox right = text(slide, 40, 320, 600, 40, "Right aligned", 20, Color.BLUE);
        right.getTextParagraphs().get(0).setTextAlign(TextParagraph.TextAlign.RIGHT);
        XSLFTextBox centered = text(slide, 40, 380, 600, 40, "Centered", 20, Color.RED);
        centered.getTextParagraphs().get(0).setTextAlign(TextParagraph.TextAlign.CENTER);
    }

    static void vietnamese(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        text(slide, 40, 40, 640, 60, "Bản trình bày tiếng Việt", 30, Color.BLACK);
        text(slide, 40, 120, 640, 120,
                "Trăm năm trong cõi người ta, chữ tài chữ mệnh khéo là ghét nhau. Ươ ỡ ặ ữ ẩ đ Đ.", 20, Color.BLACK);
        // Decomposed (NFD) text must be composed before it is measured and drawn.
        text(slide, 40, 280, 640, 40, "Tiếng Việt NFD", 20, Color.BLACK);
        XSLFTextBox mixed = text(slide, 40, 340, 640, 40, "Mixed ", 20, Color.BLACK);
        XSLFTextRun bold = mixed.getTextParagraphs().get(0).addNewTextRun();
        bold.setText("đậm nghiêng ");
        bold.setBold(true);
        bold.setItalic(true);
        XSLFTextRun plain = mixed.getTextParagraphs().get(0).addNewTextRun();
        plain.setText("English and số 12.345");
        plain.setUnderlined(true);
    }

    static void fonts(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        String[] families = {"Calibri", "Arial", "Times New Roman", "Cambria", "Courier New", "Noto Sans",
                "Not An Installed Family"};
        int y = 20;
        for (String family : families) {
            XSLFTextBox box = text(slide, 40, y, 640, 40, family + ": Thử nghiệm phông chữ", 20, Color.BLACK);
            box.getTextParagraphs().get(0).getTextRuns().get(0).setFontFamily(family);
            y += 50;
        }
        XSLFTextBox sizes = text(slide, 40, y, 640, 60, "Small", 10, Color.BLACK);
        XSLFTextRun big = sizes.getTextParagraphs().get(0).addNewTextRun();
        big.setText(" Large");
        big.setFontSize(32.0);
        XSLFTextRun sup = sizes.getTextParagraphs().get(0).addNewTextRun();
        sup.setText(" x2");
        sup.setSuperscript(true);
        XSLFTextRun strike = sizes.getTextParagraphs().get(0).addNewTextRun();
        strike.setText(" gạch");
        strike.setStrikethrough(true);
    }

    static void shapes(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        ShapeType[] types = {ShapeType.RECT, ShapeType.ROUND_RECT, ShapeType.ELLIPSE, ShapeType.TRIANGLE,
                ShapeType.DIAMOND, ShapeType.RIGHT_ARROW, ShapeType.STAR_5, ShapeType.HEXAGON, ShapeType.CHEVRON,
                ShapeType.CLOUD, ShapeType.HEART, ShapeType.WAVE};
        Color[] colors = {Color.RED, Color.ORANGE, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE,
                Color.MAGENTA, Color.PINK, Color.GRAY, Color.DARK_GRAY, new Color(0x2E5E9E), new Color(0xF2C200)};
        for (int index = 0; index < types.length; index++) {
            XSLFAutoShape shape = slide.createAutoShape();
            shape.setShapeType(types[index]);
            shape.setAnchor(new Rectangle2D.Double(30 + (index % 4) * 220, 30 + (index / 4) * 160, 180, 120));
            shape.setFillColor(colors[index]);
            shape.setLineColor(Color.BLACK);
            shape.setLineWidth(2);
            shape.setText("S" + index);
        }
        XSLFFreeformShape freeform = slide.createFreeform();
        Path2D.Double path = new Path2D.Double();
        path.moveTo(0, 50);
        path.lineTo(40, 0);
        path.quadTo(80, 20, 100, 50);
        path.curveTo(80, 90, 40, 90, 0, 50);
        path.closePath();
        freeform.setPath(path);
        freeform.setAnchor(new Rectangle2D.Double(30, 480, 150, 50));
        freeform.setFillColor(Color.LIGHT_GRAY);
        freeform.setLineColor(Color.BLACK);
    }

    static void lines(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        StrokeStyle.LineDash[] dashes = {StrokeStyle.LineDash.SOLID, StrokeStyle.LineDash.DASH,
                StrokeStyle.LineDash.DOT, StrokeStyle.LineDash.DASH_DOT, StrokeStyle.LineDash.LG_DASH,
                StrokeStyle.LineDash.SYS_DASH};
        for (int index = 0; index < dashes.length; index++) {
            XSLFConnectorShape line = slide.createConnector();
            line.setAnchor(new Rectangle2D.Double(40, 40 + index * 40, 400, 0));
            line.setLineColor(new Color(40 * index, 80, 200 - 30 * index));
            line.setLineWidth(1 + index);
            line.setLineDash(dashes[index]);
        }
        XSLFConnectorShape arrow = slide.createConnector();
        arrow.setAnchor(new Rectangle2D.Double(500, 60, 200, 120));
        arrow.setLineColor(Color.BLACK);
        arrow.setLineWidth(3);
        arrow.setLineTailDecoration(org.apache.poi.sl.usermodel.LineDecoration.DecorationShape.TRIANGLE);
        arrow.setLineHeadDecoration(org.apache.poi.sl.usermodel.LineDecoration.DecorationShape.OVAL);
        XSLFAutoShape outlineOnly = slide.createAutoShape();
        outlineOnly.setShapeType(ShapeType.RECT);
        outlineOnly.setAnchor(new Rectangle2D.Double(40, 320, 200, 100));
        outlineOnly.setFillColor(null);
        outlineOnly.setLineColor(Color.RED);
        outlineOnly.setLineWidth(4);
        XSLFAutoShape fillOnly = slide.createAutoShape();
        fillOnly.setShapeType(ShapeType.ELLIPSE);
        fillOnly.setAnchor(new Rectangle2D.Double(300, 320, 200, 100));
        fillOnly.setFillColor(Color.GREEN);
        fillOnly.setLineColor(null);
        XSLFAutoShape thin = slide.createAutoShape();
        thin.setShapeType(ShapeType.RECT);
        thin.setAnchor(new Rectangle2D.Double(560, 320, 120, 100));
        thin.setFillColor(Color.WHITE);
        thin.setLineColor(Color.BLACK);
        thin.setLineWidth(0.1);
    }

    /** Fill and stroke alpha; opaque, transparent, opaque in a row exposes graphics-state leaks. */
    static void opacity(XMLSlideShow presentation) throws UncheckedIOException {
        XSLFSlide slide = presentation.createSlide();
        XSLFAutoShape blue = slide.createAutoShape();
        blue.setShapeType(ShapeType.RECT);
        blue.setAnchor(new Rectangle2D.Double(60, 60, 300, 200));
        blue.setFillColor(Color.BLUE);

        XSLFAutoShape red = slide.createAutoShape();
        red.setShapeType(ShapeType.RECT);
        red.setAnchor(new Rectangle2D.Double(200, 120, 300, 200));
        red.setFillColor(new Color(255, 0, 0, 128));

        XSLFAutoShape green = slide.createAutoShape();
        green.setShapeType(ShapeType.ELLIPSE);
        green.setAnchor(new Rectangle2D.Double(400, 60, 200, 200));
        green.setFillColor(Color.GREEN);

        for (int index = 0; index < 4; index++) {
            int[] alphas = {255, 191, 64, 0};
            XSLFAutoShape swatch = slide.createAutoShape();
            swatch.setShapeType(ShapeType.RECT);
            swatch.setAnchor(new Rectangle2D.Double(60 + index * 110, 360, 100, 80));
            swatch.setFillColor(new Color(0, 0, 0, alphas[index]));
            swatch.setLineColor(new Color(255, 0, 255, alphas[3 - index]));
            swatch.setLineWidth(8);
        }

        XSLFAutoShape strokeAlpha = slide.createAutoShape();
        strokeAlpha.setShapeType(ShapeType.ROUND_RECT);
        strokeAlpha.setAnchor(new Rectangle2D.Double(620, 300, 80, 140));
        strokeAlpha.setFillColor(Color.YELLOW);
        strokeAlpha.setLineColor(new Color(0, 0, 255, 100));
        strokeAlpha.setLineWidth(12);

        XSLFPictureShape picture = slide.createPicture(presentation.addPicture(translucentPng(),
                PictureData.PictureType.PNG));
        picture.setAnchor(new Rectangle2D.Double(60, 470, 120, 50));

        XSLFTextBox label = text(slide, 220, 460, 400, 50, "Text above transparent shapes", 22, Color.BLACK);
        label.getTextParagraphs().get(0).getTextRuns().get(0).setFontColor(new Color(0, 0, 0, 160));

        XSLFAutoShape foreground = slide.createAutoShape();
        foreground.setShapeType(ShapeType.RECT);
        foreground.setAnchor(new Rectangle2D.Double(640, 470, 60, 50));
        foreground.setFillColor(Color.ORANGE);
    }

    static void transform(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        double[] angles = {0, 15, 45, 90, 180, 270, 333};
        for (int index = 0; index < angles.length; index++) {
            XSLFAutoShape shape = slide.createAutoShape();
            shape.setShapeType(ShapeType.RIGHT_ARROW);
            shape.setAnchor(new Rectangle2D.Double(30 + (index % 4) * 220, 40 + (index / 4) * 200, 160, 70));
            shape.setFillColor(new Color(30 * index, 120, 255 - 30 * index));
            shape.setRotation(angles[index]);
            shape.setText("R" + (int) angles[index]);
        }
        XSLFAutoShape flipH = slide.createAutoShape();
        flipH.setShapeType(ShapeType.RIGHT_ARROW);
        flipH.setAnchor(new Rectangle2D.Double(30, 440, 160, 70));
        flipH.setFillColor(Color.ORANGE);
        flipH.setFlipHorizontal(true);
        flipH.setText("flipH");
        XSLFAutoShape flipV = slide.createAutoShape();
        flipV.setShapeType(ShapeType.RIGHT_ARROW);
        flipV.setAnchor(new Rectangle2D.Double(250, 440, 160, 70));
        flipV.setFillColor(Color.PINK);
        flipV.setFlipVertical(true);
        flipV.setText("flipV");
        XSLFAutoShape both = slide.createAutoShape();
        both.setShapeType(ShapeType.RIGHT_ARROW);
        both.setAnchor(new Rectangle2D.Double(470, 440, 160, 70));
        both.setFillColor(Color.CYAN);
        both.setFlipHorizontal(true);
        both.setFlipVertical(true);
        both.setRotation(30);
        both.setText("flipHV+30");
        XSLFTextBox rotatedText = text(slide, 650, 250, 250, 40, "Rotated text 90", 18, Color.BLACK);
        rotatedText.setRotation(90);
    }

    static void groups(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        XSLFGroupShape outer = slide.createGroup();
        outer.setAnchor(new Rectangle2D.Double(60, 60, 400, 300));
        outer.setInteriorAnchor(new Rectangle2D.Double(0, 0, 200, 150));
        XSLFAutoShape a = outer.createAutoShape();
        a.setShapeType(ShapeType.RECT);
        a.setAnchor(new Rectangle2D.Double(0, 0, 100, 75));
        a.setFillColor(Color.RED);
        XSLFGroupShape inner = outer.createGroup();
        inner.setAnchor(new Rectangle2D.Double(100, 75, 100, 75));
        inner.setInteriorAnchor(new Rectangle2D.Double(0, 0, 50, 50));
        XSLFAutoShape b = inner.createAutoShape();
        b.setShapeType(ShapeType.ELLIPSE);
        b.setAnchor(new Rectangle2D.Double(0, 0, 50, 50));
        b.setFillColor(Color.BLUE);
        b.setRotation(20);
        XSLFTextBox label = inner.createTextBox();
        label.setAnchor(new Rectangle2D.Double(0, 10, 50, 20));
        label.setText("grp");

        XSLFGroupShape rotated = slide.createGroup();
        rotated.setAnchor(new Rectangle2D.Double(520, 80, 300, 150));
        rotated.setInteriorAnchor(new Rectangle2D.Double(0, 0, 150, 75));
        rotated.setRotation(25);
        rotated.setFlipHorizontal(true);
        XSLFAutoShape c = rotated.createAutoShape();
        c.setShapeType(ShapeType.RIGHT_ARROW);
        c.setAnchor(new Rectangle2D.Double(10, 10, 100, 40));
        c.setFillColor(Color.MAGENTA);
        c.setText("flip+rot");
        XSLFGroupShape nested = rotated.createGroup();
        nested.setAnchor(new Rectangle2D.Double(80, 40, 60, 30));
        nested.setInteriorAnchor(new Rectangle2D.Double(0, 0, 30, 15));
        nested.setRotation(90);
        XSLFAutoShape d = nested.createAutoShape();
        d.setShapeType(ShapeType.RECT);
        d.setAnchor(new Rectangle2D.Double(0, 0, 30, 15));
        d.setFillColor(Color.GREEN);
    }

    static void images(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        XSLFPictureShape png = slide.createPicture(presentation.addPicture(translucentPng(), PictureData.PictureType.PNG));
        png.setAnchor(new Rectangle2D.Double(40, 40, 200, 100));
        XSLFPictureShape jpeg = slide.createPicture(presentation.addPicture(jpeg(), PictureData.PictureType.JPEG));
        jpeg.setAnchor(new Rectangle2D.Double(280, 40, 200, 100));
        XSLFPictureShape cropped = slide.createPicture(presentation.addPicture(translucentPng(),
                PictureData.PictureType.PNG));
        cropped.setAnchor(new Rectangle2D.Double(40, 200, 200, 100));
        ((CTPicture) cropped.getXmlObject()).getBlipFill().addNewSrcRect().setL(50_000);
        XSLFPictureShape rotated = slide.createPicture(presentation.addPicture(jpeg(), PictureData.PictureType.JPEG));
        rotated.setAnchor(new Rectangle2D.Double(300, 200, 160, 100));
        rotated.setRotation(30);
        XSLFPictureShape flipped = slide.createPicture(presentation.addPicture(jpeg(), PictureData.PictureType.JPEG));
        flipped.setAnchor(new Rectangle2D.Double(520, 200, 160, 100));
        flipped.setFlipHorizontal(true);
        XSLFPictureShape bordered = slide.createPicture(presentation.addPicture(jpeg(), PictureData.PictureType.JPEG));
        bordered.setAnchor(new Rectangle2D.Double(40, 360, 160, 100));
        bordered.setLineColor(Color.RED);
        bordered.setLineWidth(4);
        // The same picture repeated: one embedded image object.
        for (int index = 0; index < 3; index++) {
            XSLFPictureShape repeat = slide.createPicture(presentation.addPicture(jpeg(), PictureData.PictureType.JPEG));
            repeat.setAnchor(new Rectangle2D.Double(260 + index * 140, 360, 120, 80));
        }
    }

    static void background(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        slide.getBackground().setFillColor(new Color(0xFFF2CC));
        text(slide, 40, 40, 600, 60, "Slide background", 28, Color.BLACK);
        XSLFSlide second = presentation.createSlide();
        text(second, 40, 40, 600, 60, "Default white background", 28, Color.BLACK);
    }

    static void multislide(XMLSlideShow presentation) {
        for (int index = 1; index <= 5; index++) {
            XSLFSlide slide = presentation.createSlide();
            text(slide, 40, 40, 600, 60, "Slide " + index + " — Trang " + index, 28, Color.BLACK);
            XSLFAutoShape shape = slide.createAutoShape();
            shape.setShapeType(ShapeType.ELLIPSE);
            shape.setAnchor(new Rectangle2D.Double(60 * index, 150, 120, 120));
            shape.setFillColor(new Color(50 * index, 100, 255 - 50 * index));
        }
        presentation.getSlides().get(2).setHidden(true);
    }

    static void table(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        XSLFTable table = slide.createTable();
        table.setAnchor(new Rectangle2D.Double(40, 60, 600, 200));
        for (int rowIndex = 0; rowIndex < 4; rowIndex++) {
            XSLFTableRow row = table.addRow();
            row.setHeight(40);
            for (int column = 0; column < 3; column++) {
                var cell = row.addCell();
                cell.setText(rowIndex == 0 ? "Cột " + column : "Ô " + rowIndex + "." + column);
                cell.setFillColor(rowIndex == 0 ? new Color(0x2E5E9E) : (rowIndex % 2 == 0 ? Color.LIGHT_GRAY : Color.WHITE));
                cell.setBorderColor(org.apache.poi.sl.usermodel.TableCell.BorderEdge.top, Color.BLACK);
                cell.setBorderColor(org.apache.poi.sl.usermodel.TableCell.BorderEdge.bottom, Color.BLACK);
                cell.setBorderColor(org.apache.poi.sl.usermodel.TableCell.BorderEdge.left, Color.BLACK);
                cell.setBorderColor(org.apache.poi.sl.usermodel.TableCell.BorderEdge.right, Color.BLACK);
                cell.setBorderWidth(org.apache.poi.sl.usermodel.TableCell.BorderEdge.top, 1);
                cell.setBorderWidth(org.apache.poi.sl.usermodel.TableCell.BorderEdge.bottom, 1);
                cell.setBorderWidth(org.apache.poi.sl.usermodel.TableCell.BorderEdge.left, 1);
                cell.setBorderWidth(org.apache.poi.sl.usermodel.TableCell.BorderEdge.right, 1);
            }
        }
        table.mergeCells(1, 1, 0, 1);
    }

    static void bullets(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        XSLFTextBox list = slide.createTextBox();
        list.setAnchor(new Rectangle2D.Double(40, 40, 600, 300));
        list.clearText();
        String[] items = {"Bước đầu", "Bước giữa", "Bước cuối"};
        for (String item : items) {
            XSLFTextParagraph paragraph = list.addNewTextParagraph();
            paragraph.setBulletAutoNumber(AutoNumberingScheme.arabicPeriod, 1);
            paragraph.addNewTextRun().setText(item);
        }
        for (String item : items) {
            XSLFTextParagraph paragraph = list.addNewTextParagraph();
            paragraph.setBullet(true);
            paragraph.setBulletCharacter("•");
            paragraph.setLeftMargin(30.0);
            paragraph.setIndent(-20.0);
            paragraph.addNewTextRun().setText(item + " có dấu đầu dòng");
        }
    }

    static void overlap(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        XSLFAutoShape back = slide.createAutoShape();
        back.setShapeType(ShapeType.RECT);
        back.setAnchor(new Rectangle2D.Double(72, 108, 288, 144));
        back.setFillColor(new Color(0x2E5E9E));
        XSLFAutoShape glass = slide.createAutoShape();
        glass.setShapeType(ShapeType.ELLIPSE);
        glass.setAnchor(new Rectangle2D.Double(216, 180, 288, 144));
        glass.setFillColor(new Color(0xF2, 0xC2, 0x00, 140));
        glass.setLineColor(Color.BLACK);
        glass.setLineWidth(2);
        XSLFPictureShape picture = slide.createPicture(presentation.addPicture(translucentPng(),
                PictureData.PictureType.PNG));
        picture.setAnchor(new Rectangle2D.Double(300, 120, 200, 100));
        text(slide, 360, 252, 360, 72, "Lớp trên cùng", 24, Color.BLACK);
        XSLFAutoShape front = slide.createAutoShape();
        front.setShapeType(ShapeType.RECT);
        front.setAnchor(new Rectangle2D.Double(420, 220, 100, 60));
        front.setFillColor(new Color(0, 160, 0));
    }

    /** One font on many text boxes, and one alpha on many shapes: resource caches must not grow with usage. */
    static void stress(XMLSlideShow presentation) {
        XSLFSlide slide = presentation.createSlide();
        for (int index = 0; index < 100; index++) {
            XSLFAutoShape shape = slide.createAutoShape();
            shape.setShapeType(ShapeType.RECT);
            shape.setAnchor(new Rectangle2D.Double(10 + (index % 10) * 70, 10 + (index / 10) * 50, 60, 40));
            shape.setFillColor(new Color(index * 2, 100, 255 - index * 2, 128));
            shape.setText("T" + index);
        }
        XSLFSlide second = presentation.createSlide();
        for (int index = 0; index < 40; index++) {
            text(second, 10 + (index % 4) * 220, 10 + (index / 4) * 50, 200, 40, "Hộp chữ số " + index, 16,
                    Color.BLACK);
        }
    }

    static void fourByThree(XMLSlideShow presentation) {
        presentation.setPageSize(new Dimension(720, 540));
        XSLFSlide slide = presentation.createSlide();
        text(slide, 40, 40, 600, 60, "4:3 slide", 28, Color.BLACK);
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setShapeType(ShapeType.RECT);
        shape.setAnchor(new Rectangle2D.Double(40, 120, 640, 380));
        shape.setFillColor(Color.LIGHT_GRAY);
        shape.setLineColor(Color.BLACK);
    }

    private static XSLFTextBox text(XSLFSlide slide, double x, double y, double width, double height, String value,
            double size, Color color) {
        XSLFTextBox box = slide.createTextBox();
        box.setAnchor(new Rectangle2D.Double(x, y, width, height));
        XSLFTextRun run = box.setText(value);
        run.setFontSize(size);
        run.setFontColor(color);
        return box;
    }

    static byte[] translucentPng() {
        BufferedImage image = new BufferedImage(100, 50, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(255, 0, 0, 255));
        graphics.fillRect(0, 0, 50, 50);
        graphics.setColor(new Color(0, 0, 255, 100));
        graphics.fillRect(50, 0, 50, 50);
        graphics.dispose();
        return encode(image, "png");
    }

    static byte[] jpeg() {
        BufferedImage image = new BufferedImage(120, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.ORANGE);
        graphics.fillRect(0, 0, 120, 80);
        graphics.setColor(Color.DARK_GRAY);
        graphics.fillOval(20, 10, 80, 60);
        graphics.dispose();
        return encode(image, "jpg");
    }

    private static byte[] encode(BufferedImage image, String format) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            ImageIO.write(image, format, bytes);
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
