package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import javax.imageio.ImageIO;
import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Word behaviours found missing when real contracts and registration forms
 * were converted: continuous section breaks, footer tab stops past the right
 * margin, legacy check boxes, VML picture watermarks, vertically merged
 * shaded cells and tables wider than the text area. The documents are
 * synthetic reproductions of those files.
 */
class DocxOfficeFidelityE2eTest {

    private static final String W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
            + "xmlns:v=\"urn:schemas-microsoft-com:vml\" "
            + "xmlns:o=\"urn:schemas-microsoft-com:office:office\"";

    /** A4 with 1 inch left and right margins: text area 451.45 pt from x = 72. */
    private static final String SECTION_GEOMETRY = "<w:pgSz w:w=\"11909\" w:h=\"16834\"/>"
            + "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" "
            + "w:header=\"720\" w:footer=\"720\" w:gutter=\"0\"/>";

    private static final float TEXT_LEFT = 72.0f;
    private static final float TEXT_RIGHT = 595.45f - 72.0f;

    @Test
    void continuousSectionBreaksStayOnThePageAndKeepItsFooter() throws Exception {
        String body = paragraph("Phần một của hợp đồng")
                + "<w:p><w:pPr><w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter1\"/>"
                + SECTION_GEOMETRY + "<w:pgNumType w:start=\"1\"/></w:sectPr></w:pPr></w:p>"
                + paragraph("Phần hai tiếp tục cùng trang")
                + "<w:p><w:pPr><w:sectPr><w:type w:val=\"continuous\"/>" + SECTION_GEOMETRY
                + "</w:sectPr></w:pPr></w:p>"
                + paragraph("Phần ba vẫn cùng trang")
                + "<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter2\"/>"
                + "<w:type w:val=\"continuous\"/>" + SECTION_GEOMETRY + "</w:sectPr>";

        Package docx = new Package(body)
                .footer("rIdFooter1", "footer1.xml", paragraph("Trang số một"))
                .footer("rIdFooter2", "footer2.xml", paragraph("Chân trang cũ 2/13"));
        RenderResult result = render(docx.bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Phần một", "Phần hai tiếp tục", "Phần ba vẫn", "Trang số một");
            // Word switches footers only on a page the new section starts.
            assertThat(text).doesNotContain("Chân trang cũ");
        }
    }

    @Test
    void footerRightTabPastTheMarginKeepsPageNumberOnTheTitleLine() throws Exception {
        // Center stop in the middle, right stop 16 twips past the right margin, as in the source form.
        String footer = "<w:p><w:pPr><w:tabs><w:tab w:val=\"center\" w:pos=\"4513\"/>"
                + "<w:tab w:val=\"right\" w:pos=\"9045\"/></w:tabs></w:pPr>"
                + "<w:r><w:tab/><w:t>Confidential</w:t></w:r><w:r><w:tab/></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>1</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r><w:r><w:t>/9</w:t></w:r></w:p>";
        String body = paragraph("Nội dung")
                + "<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter1\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).footer("rIdFooter1", "footer1.xml", footer).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            TextPosition title = first(glyphs, "C");
            TextPosition slash = first(glyphs, "/");
            TextPosition last = glyphs.stream().filter(glyph -> glyph.getUnicode().equals("9"))
                    .reduce((a, b) -> b).orElseThrow();

            assertThat(slash.getYDirAdj()).isCloseTo(title.getYDirAdj(), within(0.1f));
            assertThat(last.getXDirAdj() + last.getWidthDirAdj())
                    .isCloseTo(TEXT_LEFT + 9045 / 20.0f, within(0.5f));
            assertThat(last.getXDirAdj() + last.getWidthDirAdj()).isGreaterThan(TEXT_RIGHT);
        }
    }

    @Test
    void legacyCheckBoxFieldsAreDrawnAsBoxesAndCheckedOnesCrossed() throws Exception {
        String body = "<w:p>" + checkBox(false) + "<w:r><w:t xml:space=\"preserve\"> Gói 1 năm</w:t></w:r>"
                + checkBox(true) + "<w:r><w:t xml:space=\"preserve\"> Gói 3 năm</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));
            TextPosition first = first(glyphs(pdf), "G");

            assertThat(graphics.strokedRectangles).hasSize(2);
            // Two diagonals cross the checked box only.
            assertThat(graphics.strokedLines).isEqualTo(2);

            Rectangle2D box = graphics.strokedRectangles.getFirst();
            assertThat((float) box.getMinX()).isCloseTo(TEXT_LEFT, within(1.0f));
            assertThat(box.getWidth()).isCloseTo(box.getHeight(), within(0.01));
            assertThat(first.getHeightDir()).isLessThan((float) box.getHeight());
            // The label follows the box and a space on the same line.
            assertThat(first.getXDirAdj()).isGreaterThan((float) box.getMaxX());
        }
    }

    @Test
    void vmlPictureWatermarkInHeaderIsCenteredRotatedAndBehindText() throws Exception {
        String header = "<w:p><w:r><w:pict><v:shape id=\"WordPictureWatermark1\" type=\"#_x0000_t75\" "
                + "style=\"position:absolute;margin-left:0;margin-top:0;width:200pt;height:100pt;"
                + "rotation:3758752fd;z-index:-251655168;mso-position-horizontal:center;"
                + "mso-position-horizontal-relative:margin;mso-position-vertical:center;"
                + "mso-position-vertical-relative:margin\"><v:imagedata r:id=\"rIdImage\" o:title=\"logo\"/>"
                + "</v:shape></w:pict></w:r></w:p>";
        String body = paragraph("Điều khoản chung")
                + "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdHeader1\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body)
                .header("rIdHeader1", "header1.xml", header, png())
                .bytes());

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DocxUnsupportedFeatureDetector.HEADER_FOOTER_DRAWING_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));

            assertThat(graphics.images).hasSize(1);
            Matrix placement = graphics.images.getFirst();
            double degrees = Math.toDegrees(Math.atan2(placement.getShearY(), placement.getScaleX()));
            // 3758752fd = 57.35 degrees clockwise, i.e. negative in PDF space.
            assertThat(degrees).isCloseTo(-3758752 / 65536.0, within(0.1));
            // Centre of the unit square maps to the centre of the margin box.
            float centerX = placement.getTranslateX()
                    + (placement.getScaleX() + placement.getShearX()) / 2.0f;
            float centerY = placement.getTranslateY()
                    + (placement.getShearY() + placement.getScaleY()) / 2.0f;
            assertThat(centerX).isCloseTo((TEXT_LEFT + TEXT_RIGHT) / 2.0f, within(0.5f));
            assertThat(centerY).isCloseTo(841.7f / 2.0f, within(0.5f));
            assertThat(graphics.imageBeforeText).isTrue();
        }
    }

    @Test
    void verticallyMergedShadedCellKeepsSecondParagraphVisible() throws Exception {
        String shade = "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"D9D9D9\"/><w:vAlign w:val=\"center\"/>";
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"4500\"/><w:gridCol w:w=\"4529\"/></w:tblGrid>"
                + "<w:tr><w:trPr><w:trHeight w:val=\"300\"/></w:trPr>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4500\" w:type=\"dxa\"/><w:vMerge w:val=\"restart\"/>" + shade + "</w:tcPr>"
                + paragraph("Sản phẩm dịch vụ") + paragraph("Khách hàng tích chọn") + "</w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4529\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Chứng thư số") + "</w:tc></w:tr>"
                + "<w:tr><w:trPr><w:trHeight w:val=\"300\"/></w:trPr>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4500\" w:type=\"dxa\"/><w:vMerge/>" + shade + "</w:tcPr><w:p/></w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4529\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Gói 1 năm") + "</w:tc></w:tr>"
                + "</w:tbl><w:p/><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));
            List<Rectangle2D> grey = graphics.fills;
            TextPosition second = first(glyphs(pdf), "K");
            float baseline = 841.7f - second.getYDirAdj();

            assertThat(grey).hasSize(1);
            // The single fill spans both rows and lies under the second paragraph, not over it.
            assertThat(grey.getFirst().getMinY()).isLessThan(baseline - 3.0f);
            assertThat(graphics.textAfterLastFill).isTrue();
        }
    }

    @Test
    void mergedCellWidensItsColumnsForAnUnbreakablePlaceholder() throws Exception {
        String placeholder = "{{nguoi_dai_dien_phap_luat}}";
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"1500\"/><w:gridCol w:w=\"700\"/><w:gridCol w:w=\"6829\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"1500\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Họ tên") + "</w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"700\" w:type=\"dxa\"/><w:gridSpan w:val=\"2\"/></w:tcPr>"
                + paragraph("x") + "</w:tc></w:tr>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"2200\" w:type=\"dxa\"/><w:gridSpan w:val=\"2\"/></w:tcPr>"
                + paragraph(placeholder) + "</w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"6829\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Chức vụ") + "</w:tc></w:tr>"
                + "</w:tbl><w:p/><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            TextPosition open = first(glyphs, "{");
            TextPosition close = glyphs.stream().filter(glyph -> glyph.getUnicode().equals("}"))
                    .reduce((a, b) -> b).orElseThrow();

            assertThat(close.getYDirAdj()).isCloseTo(open.getYDirAdj(), within(0.1f));
            assertThat(new PDFTextStripper().getText(pdf)).contains(placeholder);
        }
    }

    @Test
    void tableWithPreferredWidthWiderThanTextAreaKeepsItsGrid() throws Exception {
        // 9300 twips preferred width is 13.6 pt wider than the 9029 twip text area.
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9300\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"4650\"/><w:gridCol w:w=\"4650\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"4650\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Trái") + "</w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4650\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Phải") + "</w:tc></w:tr>"
                + "</w:tbl><w:p/><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            TextPosition right = first(glyphs(pdf), "P");

            assertThat(right.getXDirAdj()).isCloseTo(TEXT_LEFT + 4650 / 20.0f + 5.4f, within(0.5f));
        }
    }

    private static String paragraph(String text) {
        return "<w:p><w:r><w:t xml:space=\"preserve\">" + text + "</w:t></w:r></w:p>";
    }

    private static String checkBox(boolean checked) {
        return "<w:r><w:fldChar w:fldCharType=\"begin\"><w:ffData><w:name w:val=\"Check1\"/><w:enabled/>"
                + "<w:checkBox><w:sizeAuto/><w:default w:val=\"" + (checked ? 1 : 0) + "\"/></w:checkBox>"
                + "</w:ffData></w:fldChar></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> FORMCHECKBOX </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>";
    }

    private static RenderResult render(byte[] source) throws Exception {
        return FiscaPdfMaker.createRenderer().render(
                RenderRequest.builder(InputDocument.of(source, "input.docx")).build());
    }

    private static List<TextPosition> glyphs(PDDocument pdf) throws IOException {
        List<TextPosition> result = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void processTextPosition(TextPosition text) {
                result.add(text);
            }
        };
        stripper.getText(pdf);
        return result;
    }

    private static TextPosition first(List<TextPosition> glyphs, String unicode) {
        return glyphs.stream().filter(glyph -> glyph.getUnicode().equals(unicode)).findFirst().orElseThrow();
    }

    private static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    /** Stroked rectangles and lines, filled rectangles and image placements of a page, in order. */
    private static final class Graphics extends PDFGraphicsStreamEngine {

        private final GeneralPath path = new GeneralPath();
        private final List<Rectangle2D> strokedRectangles = new ArrayList<>();
        private final List<Rectangle2D> fills = new ArrayList<>();
        private final List<Matrix> images = new ArrayList<>();
        private int strokedLines;
        private boolean rectangle;
        private int lineSegments;
        private boolean imageBeforeText;
        private boolean textAfterLastFill;
        private boolean textSeen;

        private Graphics(PDPage page) {
            super(page);
        }

        static Graphics of(PDPage page) throws IOException {
            Graphics graphics = new Graphics(page);
            graphics.processPage(page);
            return graphics;
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            path.moveTo(p0.getX(), p0.getY());
            path.lineTo(p1.getX(), p1.getY());
            path.lineTo(p2.getX(), p2.getY());
            path.lineTo(p3.getX(), p3.getY());
            path.closePath();
            rectangle = true;
        }

        @Override
        public void strokePath() {
            if (rectangle) {
                strokedRectangles.add(path.getBounds2D());
            } else {
                strokedLines += lineSegments;
            }

            endPath();
        }

        @Override
        public void fillPath(int windingRule) {
            Rectangle2D bounds = path.getBounds2D();

            // Borders are thin fills; keep only cell shading.
            if (bounds.getWidth() > 2.0 && bounds.getHeight() > 2.0) {
                fills.add(bounds);
                textAfterLastFill = false;
            }

            endPath();
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            fillPath(windingRule);
        }

        @Override
        public void drawImage(PDImage image) {
            images.add(getGraphicsState().getCurrentTransformationMatrix().clone());
            imageBeforeText = !textSeen;
        }

        @Override
        protected void showGlyph(Matrix textRenderingMatrix, org.apache.pdfbox.pdmodel.font.PDFont font,
                                 int code, org.apache.pdfbox.util.Vector displacement) throws IOException {
            textSeen = true;
            textAfterLastFill = true;
            super.showGlyph(textRenderingMatrix, font, code, displacement);
        }

        @Override
        public void clip(int windingRule) {
        }

        @Override
        public void moveTo(float x, float y) {
            path.moveTo(x, y);
        }

        @Override
        public void lineTo(float x, float y) {
            path.lineTo(x, y);
            lineSegments++;
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            path.curveTo(x1, y1, x2, y2, x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            return path.getCurrentPoint();
        }

        @Override
        public void closePath() {
            path.closePath();
        }

        @Override
        public void endPath() {
            path.reset();
            rectangle = false;
            lineSegments = 0;
        }

        @Override
        public void shadingFill(COSName shadingName) {
        }
    }

    /** A minimal WordprocessingML package with optional header and footer parts. */
    private static final class Package {

        private final String body;
        private final Map<String, byte[]> parts = new LinkedHashMap<>();
        private final StringBuilder relationships = new StringBuilder();
        private final StringBuilder overrides = new StringBuilder();

        Package(String body) {
            this.body = body;
        }

        Package footer(String id, String name, String content) {
            return part(id, name, "footer", "ftr", content, null);
        }

        Package header(String id, String name, String content, byte[] image) {
            return part(id, name, "header", "hdr", content, image);
        }

        private Package part(String id, String name, String type, String root, String content, byte[] image) {
            String relationshipType = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
            relationships.append("<Relationship Id=\"").append(id).append("\" Type=\"")
                    .append(relationshipType).append(type).append("\" Target=\"").append(name).append("\"/>");
            overrides.append("<Override PartName=\"/word/").append(name)
                    .append("\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.")
                    .append(type).append("+xml\"/>");
            parts.put("word/" + name, xml("<w:" + root + " " + W + ">" + content + "</w:" + root + ">"));

            if (image != null) {
                parts.put("word/media/image1.png", image);
                parts.put("word/_rels/" + name + ".rels", xml(
                        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                                + "<Relationship Id=\"rIdImage\" Type=\"" + relationshipType
                                + "image\" Target=\"media/image1.png\"/></Relationships>"));
            }

            return this;
        }

        byte[] bytes() throws IOException {
            String relationshipType = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
            Map<String, byte[]> all = new LinkedHashMap<>();
            all.put("[Content_Types].xml", xml(
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                            + "<Default Extension=\"png\" ContentType=\"image/png\"/>"
                            + "<Override PartName=\"/word/document.xml\" ContentType=\"application/"
                            + "vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                            + overrides + "</Types>"));
            all.put("_rels/.rels", xml(
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"" + relationshipType
                            + "officeDocument\" Target=\"word/document.xml\"/></Relationships>"));
            all.put("word/_rels/document.xml.rels", xml(
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + relationships + "</Relationships>"));
            all.put("word/document.xml", xml("<w:document " + W + "><w:body>" + body + "</w:body></w:document>"));
            all.putAll(parts);

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();

            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, byte[]> part : all.entrySet()) {
                    zip.putNextEntry(new ZipEntry(part.getKey()));
                    zip.write(part.getValue());
                    zip.closeEntry();
                }
            }

            return bytes.toByteArray();
        }

        private static byte[] xml(String content) {
            return ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" + content)
                    .getBytes(StandardCharsets.UTF_8);
        }
    }
}
