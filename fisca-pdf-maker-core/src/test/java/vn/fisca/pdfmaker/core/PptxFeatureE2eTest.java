package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.sl.usermodel.AutoNumberingScheme;
import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.sl.usermodel.TableCell;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFPictureData;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableRow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.presentationml.x2006.main.CTPicture;
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.RenderException;
import vn.fisca.pdfmaker.api.exception.UnsupportedFormatException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PptxFeatureE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void appliesImageCropShapeRotationAndGroupTransform() throws Exception {
        byte[] source = presentation(presentation -> {
            XSLFSlide slide = presentation.createSlide();

            XSLFPictureData data = presentation.addPicture(
                    halfRedHalfBluePng(),
                    PictureData.PictureType.PNG
            );
            XSLFPictureShape picture = slide.createPicture(data);
            picture.setAnchor(new Rectangle2D.Double(100, 100, 200, 100));
            // Keep only the right, blue half of the image.
            ((CTPicture) picture.getXmlObject()).getBlipFill()
                    .addNewSrcRect()
                    .setL(50_000);

            XSLFAutoShape rotated = slide.createAutoShape();
            rotated.setShapeType(ShapeType.RECT);
            rotated.setAnchor(new Rectangle2D.Double(500, 100, 200, 50));
            rotated.setFillColor(Color.GREEN);
            rotated.setRotation(90);

            XSLFGroupShape group = slide.createGroup();
            group.setAnchor(new Rectangle2D.Double(100, 300, 200, 100));
            group.setInteriorAnchor(new Rectangle2D.Double(0, 0, 400, 200));
            XSLFAutoShape child = group.createAutoShape();
            child.setShapeType(ShapeType.RECT);
            child.setAnchor(new Rectangle2D.Double(200, 0, 200, 100));
            child.setFillColor(Color.MAGENTA);
        });

        RenderResult result = render(source);

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            BufferedImage page = new PDFRenderer(pdf)
                    .renderImageWithDPI(0, 72.0f);

            assertThat(rgb(page, 150, 150)).isEqualTo(0x0000FF);
            assertThat(rgb(page, 290, 150)).isEqualTo(0x0000FF);

            assertThat(rgb(page, 600, 40)).isEqualTo(0x00FF00);
            assertThat(rgb(page, 600, 210)).isEqualTo(0x00FF00);
            assertThat(rgb(page, 520, 125)).isEqualTo(0xFFFFFF);

            assertThat(rgb(page, 250, 320)).isEqualTo(0xFF00FF);
            assertThat(rgb(page, 150, 320)).isEqualTo(0xFFFFFF);
            assertThat(rgb(page, 250, 370)).isEqualTo(0xFFFFFF);
        }
    }

    @Test
    void rendersTablesNumberingAndSkipsHiddenObjects() throws Exception {
        byte[] source = presentation(presentation -> {
            XSLFSlide slide = presentation.createSlide();

            XSLFTextBox list = slide.createTextBox();
            list.setAnchor(new Rectangle2D.Double(40, 20, 400, 120));
            list.clearText();

            for (String item : new String[]{"Bước đầu", "Bước giữa",
                    "Bước cuối"}) {
                XSLFTextParagraph paragraph = list.addNewTextParagraph();
                paragraph.setBulletAutoNumber(
                        AutoNumberingScheme.arabicPeriod,
                        1
                );
                paragraph.addNewTextRun().setText(item);
            }

            XSLFTable table = slide.createTable();
            table.setAnchor(new Rectangle2D.Double(40, 200, 400, 80));

            for (int rowIndex = 0; rowIndex < 2; rowIndex++) {
                XSLFTableRow row = table.addRow();
                row.setHeight(40);

                for (int column = 0; column < 2; column++) {
                    var cell = row.addCell();
                    cell.setText("Ô " + (rowIndex + 1) + "-" + (column + 1));
                    cell.setBorderColor(TableCell.BorderEdge.bottom,
                            Color.BLACK);
                    cell.setBorderWidth(TableCell.BorderEdge.bottom, 1.0);
                }
            }

            table.setColumnWidth(0, 200);
            table.setColumnWidth(1, 200);

            XSLFTextBox hidden = slide.createTextBox();
            hidden.setAnchor(new Rectangle2D.Double(40, 400, 400, 40));
            hidden.setText("Hộp ẩn");
            ((CTShape) hidden.getXmlObject()).getNvSpPr()
                    .getCNvPr()
                    .setHidden(true);

            presentation.createSlide().setHidden(true);
        });

        RenderResult result = render(source);

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(1);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            String text = text(pdf);

            assertThat(text).containsSubsequence(
                    "1.", "Bước đầu",
                    "2.", "Bước giữa",
                    "3.", "Bước cuối"
            );
            assertThat(text).containsSubsequence(
                    "Ô 1-1", "Ô 1-2", "Ô 2-1", "Ô 2-2"
            );
            assertThat(text).doesNotContain("Hộp ẩn");
        }
    }

    @Test
    void warnsForChartsEffectsAnimationsAndMissingGlyphs() throws Exception {
        byte[] source = presentation(presentation -> {
            XSLFSlide slide = presentation.createSlide();

            XSLFAutoShape shadowed = slide.createAutoShape();
            shadowed.setShapeType(ShapeType.RECT);
            shadowed.setAnchor(new Rectangle2D.Double(40, 40, 300, 80));
            shadowed.setText("Hộp có bóng 😀");
            ((CTShape) shadowed.getXmlObject()).getSpPr()
                    .addNewEffectLst()
                    .addNewOuterShdw();

            slide.addChart(
                    presentation.createChart(),
                    new Rectangle2D.Double(40, 200, 300, 200)
            );
            slide.getXmlObject().addNewTiming();
        });

        RenderResult result = render(source);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactlyInAnyOrder(
                        PptxRenderer.ANIMATION_WARNING_CODE,
                        PptxRenderer.EFFECT_WARNING_CODE,
                        PptxRenderer.CHART_WARNING_CODE,
                        PptxRenderer.MISSING_GLYPH_WARNING_CODE
                );
        assertThat(result.warnings())
                .filteredOn(warning -> warning.code()
                        .equals(PptxRenderer.EFFECT_WARNING_CODE))
                .singleElement()
                .extracting(RenderWarning::message)
                .asString()
                .contains("slide 1");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf)).contains("Hộp có bóng ?");
        }

        assertThatThrownBy(() -> render(
                source,
                RenderOptions.builder().failOnWarnings(true).build()
        ))
                .isInstanceOf(RenderException.class)
                .hasMessageContaining(PptxRenderer.CHART_WARNING_CODE);
    }

    @Test
    void presentationWithOnlyHiddenSlidesStillProducesValidPdf()
            throws Exception {
        byte[] source = presentation(presentation ->
                presentation.createSlide().setHidden(true));

        RenderResult result = render(source);

        assertThat(result.metadata().pageCount()).isEqualTo(1);
        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(PptxRenderer.NO_SLIDES_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
        }
    }

    @Test
    void rejectsFormatsOutsideOfficeOpenXml() throws Exception {
        byte[] html = "<html><body>Không hỗ trợ</body></html>"
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> render(html))
                .isInstanceOf(UnsupportedFormatException.class)
                .hasMessageContaining("UNKNOWN");
    }

    private interface Author {
        void write(XMLSlideShow presentation) throws IOException;
    }

    private static byte[] presentation(Author author) throws IOException {
        try (XMLSlideShow presentation = new XMLSlideShow();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            author.write(presentation);
            presentation.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static byte[] halfRedHalfBluePng() throws IOException {
        BufferedImage image = new BufferedImage(
                100, 50, BufferedImage.TYPE_INT_RGB
        );
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 50, 50);
        graphics.setColor(Color.BLUE);
        graphics.fillRect(50, 0, 50, 50);
        graphics.dispose();

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    private static RenderResult render(byte[] source) throws Exception {
        return render(source, RenderOptions.defaults());
    }

    private static RenderResult render(
            byte[] source,
            RenderOptions options
    ) throws Exception {
        DefaultDocumentRenderer renderer = new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts"))
        );

        return renderer.render(RenderRequest.builder(
                        InputDocument.of(source, "input.pptx")
                )
                .options(options)
                .build());
    }

    private static int rgb(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    private static String text(PDDocument pdf) throws IOException {
        return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
    }
}
