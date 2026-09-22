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
import vn.fisca.pdfmaker.api.DocumentRenderer;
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
 * shaded cells, tables wider than the text area, row heights that exclude
 * borders, empty section-break paragraphs, space narrowing in justified
 * lines, cells wrapped in content controls, simple line shapes, floating
 * pictures anchored in table cells, REF fields, list counters shared between
 * numbering instances, double borders and nested tables ending a cell. The
 * documents are synthetic reproductions of those files.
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

    private static final String MC = "http://schemas.openxmlformats.org/markup-compatibility/2006";
    private static final String WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
    private static final String A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String WPS = "http://schemas.microsoft.com/office/word/2010/wordprocessingShape";
    private static final String PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";

    private static final float PAGE_HEIGHT = 16834 / 20.0f;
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

    /**
     * A header watermark appears on every page but is one picture: it must be
     * embedded once. POI returns a fresh copy of the picture bytes each time,
     * and keying the image cache by array identity embedded (and re-encoded)
     * hd-hkd.docx's 1.5 megapixel watermark once per page.
     */
    @Test
    void headerPictureIsEmbeddedOnceForAllPages() throws Exception {
        String header = "<w:p><w:r><w:pict><v:shape id=\"WordPictureWatermark1\" type=\"#_x0000_t75\" "
                + "style=\"position:absolute;margin-left:0;margin-top:0;width:200pt;height:100pt;"
                + "z-index:-251655168;mso-position-horizontal:center;mso-position-horizontal-relative:margin;"
                + "mso-position-vertical:center;mso-position-vertical-relative:margin\">"
                + "<v:imagedata r:id=\"rIdImage\" o:title=\"logo\"/></v:shape></w:pict></w:r></w:p>";
        String pageBreak = "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>";
        String body = paragraph("Một") + pageBreak + paragraph("Hai") + pageBreak + paragraph("Ba")
                + "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdHeader1\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).header("rIdHeader1", "header1.xml", header, png()).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);
            java.util.Set<Object> images = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

            for (PDPage page : pdf.getPages()) {
                for (COSName name : page.getResources().getXObjectNames()) {
                    images.add(page.getResources().getXObject(name).getCOSObject());
                }
            }

            assertThat(images).hasSize(1);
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

    @Test
    void rowHeightIsMeasuredBetweenTheHorizontalBorders() throws Exception {
        // 454 twips = 22.7 pt per row; 1.5 pt borders are added on top of it, as Word does.
        String border = "w:val=\"single\" w:sz=\"12\" w:space=\"0\" w:color=\"auto\"/>";
        String row = "<w:tr><w:trPr><w:trHeight w:val=\"454\"/></w:trPr>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"9029\" w:type=\"dxa\"/></w:tcPr>%s</w:tc></w:tr>";
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/><w:tblBorders>"
                + "<w:top " + border + "<w:bottom " + border + "<w:insideH " + border
                + "</w:tblBorders></w:tblPr><w:tblGrid><w:gridCol w:w=\"9029\"/></w:tblGrid>"
                + row.formatted(paragraph("Alpha")) + row.formatted(paragraph("Bravo"))
                + row.formatted(paragraph("Charlie")) + "</w:tbl>"
                + paragraph("Delta") + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            float first = first(glyphs, "A").getYDirAdj();
            float second = first(glyphs, "B").getYDirAdj();
            float third = first(glyphs, "C").getYDirAdj();
            float after = first(glyphs, "D").getYDirAdj();

            assertThat(second - first).isCloseTo(22.7f + 1.5f, within(0.05f));
            assertThat(third - second).isCloseTo(22.7f + 1.5f, within(0.05f));
            // The last row also carries the table's bottom border.
            assertThat(after - third).isCloseTo(22.7f + 1.5f, within(0.05f));
        }
    }

    @Test
    void emptyParagraphCarryingBreakToContinuousSectionTakesNoSpace() throws Exception {
        String first = "<w:p><w:pPr><w:spacing w:after=\"120\"/></w:pPr>"
                + "<w:r><w:t>Hôm nay, chúng tôi gồm:</w:t></w:r></w:p>";
        String sectionBreak = "<w:p><w:pPr><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr></w:pPr></w:p>";
        String last = paragraph("Bên sử dụng dịch vụ") + "<w:sectPr><w:type w:val=\"continuous\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        float withBreak = gapBetween(render(new Package(first + sectionBreak + last).bytes()));
        float withoutBreak = gapBetween(render(new Package(first + last).bytes()));

        assertThat(withBreak).isCloseTo(withoutBreak, within(0.05f));
    }

    /**
     * The break paragraph folds into a preceding paragraph of its section
     * only. Measured on gdk-hkd.docx: after a table, and as the only
     * paragraph of a section, it takes the line an empty paragraph takes.
     */
    @Test
    void emptySectionBreakParagraphKeepsItsLineWithoutAParagraphBeforeIt() throws Exception {
        String sectionBreak = "<w:p><w:pPr><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr></w:pPr></w:p>";
        String continuousBreak = "<w:p><w:pPr><w:sectPr><w:type w:val=\"continuous\"/>"
                + SECTION_GEOMETRY + "</w:sectPr></w:pPr></w:p>";
        String empty = "<w:p/>";
        String table = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"9029\"/></w:tblGrid><w:tr><w:tc><w:tcPr>"
                + "<w:tcW w:w=\"9029\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Alpha") + "</w:tc></w:tr></w:tbl>";
        String first = paragraph("Alpha");
        String last = paragraph("Zulu") + "<w:sectPr><w:type w:val=\"continuous\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        assertThat(gapBetween(render(new Package(table + sectionBreak + last).bytes())))
                .isCloseTo(gapBetween(render(new Package(table + empty + last).bytes())), within(0.05f));
        assertThat(gapBetween(render(new Package(first + sectionBreak + continuousBreak + last).bytes())))
                .isCloseTo(gapBetween(render(new Package(first + empty + last).bytes())), within(0.05f));
    }

    /**
     * No {@code w:sz} anywhere: Word prints 10pt when the package has a
     * styles part (YeuCauTamDungDungChuKySo-CSG-2.docx lines sit 15.0pt apart
     * at 1.3 spacing, Times New Roman 10pt) and falls back to its own 11pt
     * Normal template without one.
     */
    @Test
    void textWithoutASizeIsTenPointWhenTheDocumentHasStyles() throws Exception {
        String body = paragraph("Kích thước") + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";
        String styles = "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\"/>"
                + "</w:rPr></w:rPrDefault></w:docDefaults>";

        try (PDDocument pdf = Loader.loadPDF(render(new Package(body).styles(styles).bytes()).output())) {
            assertThat(glyphs(pdf).getFirst().getFontSizeInPt()).isEqualTo(10.0f);
        }

        try (PDDocument pdf = Loader.loadPDF(render(new Package(body).bytes()).output())) {
            assertThat(glyphs(pdf).getFirst().getFontSizeInPt()).isEqualTo(11.0f);
        }
    }

    @Test
    void justifiedLineNarrowsItsSpacesToKeepAWordThatAlmostFits() throws Exception {
        String text = "một hai ba bốn năm sáu bảy tám chín mười một hai ba bốn năm sáu bảy cuối";
        float natural = lineWidth(render(new Package(indentedParagraph("left", 0, text)
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>").bytes()));
        float textWidth = 9029 / 20.0f;
        // Right indents leaving the text 0.5 pt (inside 8% of 17 spaces) and 12 pt too little room.
        int slightlyShort = Math.round((textWidth - natural + 0.5f) * 20);
        int clearlyShort = Math.round((textWidth - natural + 12.0f) * 20);

        assertThat(lineCount(render(new Package(indentedParagraph("both", slightlyShort, text)
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>").bytes()))).isEqualTo(1);
        assertThat(lineCount(render(new Package(indentedParagraph("left", slightlyShort, text)
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>").bytes()))).isEqualTo(2);
        assertThat(lineCount(render(new Package(indentedParagraph("both", clearlyShort, text)
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>").bytes()))).isEqualTo(2);

        RenderResult squeezed = render(new Package(indentedParagraph("both", slightlyShort, text)
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>").bytes());
        assertThat(lineWidth(squeezed)).isCloseTo(textWidth - slightlyShort / 20.0f, within(0.1f));
    }

    @Test
    void cellInsideContentControlKeepsItsColumn() throws Exception {
        String cell = "<w:tc><w:tcPr><w:tcW w:w=\"3000\" w:type=\"dxa\"/></w:tcPr>%s</w:tc>";
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9000\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"3000\"/><w:gridCol w:w=\"3000\"/><w:gridCol w:w=\"3000\"/></w:tblGrid>"
                + "<w:tr>" + cell.formatted(paragraph("USB token"))
                + "<w:sdt><w:sdtPr/><w:sdtContent>" + cell.formatted(paragraph("500.000")) + "</w:sdtContent></w:sdt>"
                + cell.formatted(paragraph("Thành tiền")) + "</w:tr></w:tbl><w:p/>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);

            assertThat(new PDFTextStripper().getText(pdf)).contains("USB token", "500.000", "Thành tiền");
            assertThat(first(glyphs, "5").getXDirAdj()).isCloseTo(TEXT_LEFT + 3000 / 20.0f + 5.4f, within(0.5f));
            assertThat(first(glyphs, "T").getXDirAdj()).isCloseTo(TEXT_LEFT + 6000 / 20.0f + 5.4f, within(0.5f));
        }
    }

    @Test
    void lineShapeAnchoredInTableCellIsDrawnFromTheCellAndParagraph() throws Exception {
        // The rule under "Độc lập – Tự do – Hạnh phúc": a DrawingML line with its VML fallback.
        String line = "<w:r><mc:AlternateContent xmlns:mc=\"" + MC + "\"><mc:Choice Requires=\"wps\">"
                + "<w:drawing><wp:anchor xmlns:wp=\"" + WP + "\" distT=\"0\" distB=\"0\" distL=\"114300\" "
                + "distR=\"114300\" simplePos=\"0\" relativeHeight=\"2\" behindDoc=\"0\" locked=\"0\" "
                + "layoutInCell=\"1\" allowOverlap=\"1\"><wp:simplePos x=\"0\" y=\"0\"/>"
                + "<wp:positionH relativeFrom=\"column\"><wp:posOffset>1169670</wp:posOffset></wp:positionH>"
                + "<wp:positionV relativeFrom=\"paragraph\"><wp:posOffset>216535</wp:posOffset></wp:positionV>"
                + "<wp:extent cx=\"1569720\" cy=\"0\"/><wp:wrapNone/><wp:docPr id=\"1\" name=\"Line 1\"/>"
                + "<a:graphic xmlns:a=\"" + A + "\"><a:graphicData uri=\"" + WPS + "\">"
                + "<wps:wsp xmlns:wps=\"" + WPS + "\"><wps:cNvCnPr/><wps:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/>"
                + "<a:ext cx=\"1569720\" cy=\"0\"/></a:xfrm><a:prstGeom prst=\"line\"><a:avLst/></a:prstGeom>"
                + "</wps:spPr><wps:style><a:lnRef idx=\"1\"><a:schemeClr val=\"dk1\"/></a:lnRef>"
                + "<a:fillRef idx=\"0\"><a:schemeClr val=\"dk1\"/></a:fillRef></wps:style><wps:bodyPr/>"
                + "</wps:wsp></a:graphicData></a:graphic></wp:anchor></w:drawing></mc:Choice>"
                + "<mc:Fallback><w:pict><v:line style=\"position:absolute;z-index:2;"
                + "mso-position-horizontal-relative:text;mso-position-vertical-relative:text\" "
                + "from=\"92.1pt,17.05pt\" to=\"215.7pt,17.05pt\" strokeweight=\".5pt\"/></w:pict>"
                + "</mc:Fallback></mc:AlternateContent></w:r>";
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"9029\"/></w:tblGrid><w:tr><w:tc>"
                + "<w:tcPr><w:tcW w:w=\"9029\" w:type=\"dxa\"/></w:tcPr>"
                + "<w:p><w:pPr><w:spacing w:before=\"60\"/></w:pPr>" + line
                + "<w:r><w:t>Độc lập – Tự do – Hạnh phúc</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));

            // Drawn once, from the DrawingML choice.
            assertThat(graphics.strokedPaths).hasSize(1);
            Rectangle2D stroke = graphics.strokedPaths.getFirst();
            float cellText = TEXT_LEFT + 5.4f;
            assertThat((float) stroke.getMinX()).isCloseTo(cellText + 92.1f, within(0.05f));
            assertThat((float) stroke.getMaxX()).isCloseTo(cellText + 92.1f + 123.6f, within(0.05f));
            // Measured from the paragraph top, above its 3 pt space before.
            assertThat((float) stroke.getMinY()).isCloseTo(PAGE_HEIGHT - 72.0f - 17.05f, within(0.05f));
            assertThat(graphics.strokedPathWidths.getFirst()).isCloseTo(0.5f, within(0.01f));
        }
    }

    @Test
    void absoluteVmlLineInBodyIsDrawn() throws Exception {
        String body = "<w:p><w:r><w:t>Tiêu đề</w:t></w:r><w:r><w:pict><v:line style=\"position:absolute;"
                + "mso-position-horizontal-relative:text;mso-position-vertical-relative:text\" "
                + "from=\"10pt,20pt\" to=\"110pt,20pt\" strokecolor=\"#1F4E79\" strokeweight=\"1pt\"/>"
                + "</w:pict></w:r></w:p><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));

            assertThat(graphics.strokedPaths).hasSize(1);
            Rectangle2D stroke = graphics.strokedPaths.getFirst();
            assertThat((float) stroke.getMinX()).isCloseTo(TEXT_LEFT + 10.0f, within(0.05f));
            assertThat((float) stroke.getWidth()).isCloseTo(100.0f, within(0.05f));
            assertThat((float) stroke.getMinY()).isCloseTo(PAGE_HEIGHT - 72.0f - 20.0f, within(0.05f));
            assertThat(graphics.strokedPathWidths.getFirst()).isCloseTo(1.0f, within(0.01f));
        }
    }

    @Test
    void floatingPictureInsideTableCellIsDrawnInTheCell() throws Exception {
        String picture = "<w:r><w:drawing><wp:anchor xmlns:wp=\"" + WP + "\" simplePos=\"0\" relativeHeight=\"1\" "
                + "behindDoc=\"0\" locked=\"0\" layoutInCell=\"1\" allowOverlap=\"1\">"
                + "<wp:simplePos x=\"0\" y=\"0\"/>"
                + "<wp:positionH relativeFrom=\"column\"><wp:posOffset>254000</wp:posOffset></wp:positionH>"
                + "<wp:positionV relativeFrom=\"paragraph\"><wp:posOffset>0</wp:posOffset></wp:positionV>"
                + "<wp:extent cx=\"508000\" cy=\"254000\"/><wp:wrapNone/><wp:docPr id=\"2\" name=\"Logo\"/>"
                + "<a:graphic xmlns:a=\"" + A + "\"><a:graphicData uri=\"" + PIC + "\">"
                + "<pic:pic xmlns:pic=\"" + PIC + "\"><pic:nvPicPr><pic:cNvPr id=\"0\" name=\"logo.png\"/>"
                + "<pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdImage\"/></pic:blipFill>"
                + "<pic:spPr><a:prstGeom prst=\"rect\"/></pic:spPr></pic:pic></a:graphicData></a:graphic>"
                + "</wp:anchor></w:drawing></w:r>";
        String header = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"4500\"/><w:gridCol w:w=\"4529\"/></w:tblGrid><w:tr>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4500\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Công ty") + "</w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4529\" w:type=\"dxa\"/></w:tcPr><w:p>" + picture
                + "<w:r><w:t>Mẫu số 01</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>";
        String body = paragraph("Nội dung") + "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdHeader1\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).header("rIdHeader1", "header1.xml", header, png()).bytes());

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));

            assertThat(graphics.images).hasSize(1);
            Matrix placement = graphics.images.getFirst();
            assertThat(placement.getTranslateX()).isCloseTo(TEXT_LEFT + 4500 / 20.0f + 5.4f + 20.0f, within(0.05f));
            assertThat(placement.getScalingFactorX()).isCloseTo(40.0f, within(0.05f));
        }
    }

    /**
     * A bookmark spanning table cells is pasted as the whole row, on the
     * source table's grid and with its outer borders, between the two halves
     * of the paragraph: Word's PDF of HD-CA.docx repeats "Tổng cộng" and the
     * amount at the x of the source row.
     */
    @Test
    void refFieldToTableCellsPastesTheirWholeRow() throws Exception {
        // The stored result is empty, as in the contract: Word shows the bookmarked total when exporting.
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/><w:tblBorders>"
                + "<w:top w:val=\"double\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>"
                + "<w:bottom w:val=\"double\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>"
                + "<w:insideH w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/></w:tblBorders></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"4500\"/><w:gridCol w:w=\"4529\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"4500\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Thuế") + "</w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4529\" w:type=\"dxa\"/></w:tcPr>" + paragraph("110.000") + "</w:tc></w:tr>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"4500\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Tổng cộng") + "</w:tc>"
                + "<w:bookmarkStart w:id=\"0\" w:name=\"TongCong\"/>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"4529\" w:type=\"dxa\"/></w:tcPr>" + paragraph("1.375.000") + "</w:tc>"
                + "<w:bookmarkEnd w:id=\"0\"/></w:tr></w:tbl>"
                + "<w:p><w:r><w:t xml:space=\"preserve\">Giá trị Hợp đồng: </w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> REF TongCong \\* MERGEFORMAT</w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
                + "<w:r><w:t>VNĐ</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t xml:space=\"preserve\">Bằng chữ: </w:t></w:r>"
                + "<w:fldSimple w:instr=\" REF Inline \"><w:r><w:t>cũ</w:t></w:r></w:fldSimple></w:p>"
                + "<w:p><w:bookmarkStart w:id=\"1\" w:name=\"Inline\"/><w:r><w:t>một triệu</w:t></w:r>"
                + "<w:bookmarkEnd w:id=\"1\"/></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            String text = new PDFTextStripper().getText(pdf);
            List<TextPosition> glyphs = glyphs(pdf);
            float label = first(glyphs, "G").getYDirAdj();
            float currency = first(glyphs, "V").getYDirAdj();
            List<TextPosition> totals = glyphs.stream().filter(glyph -> glyph.getUnicode().equals("T")).toList();
            List<TextPosition> amounts = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals("1") && glyph.getYDirAdj() > totals.get(1).getYDirAdj() - 1.0f)
                    .toList();

            // "Thuế" is not pasted: only the bookmarked row is.
            assertThat(totals).hasSize(3);
            assertThat(text).containsOnlyOnce("Thuế").containsOnlyOnce("110.000");
            TextPosition sourceTotal = totals.get(1);
            TextPosition pastedTotal = totals.get(2);
            TextPosition pastedAmount = amounts.getLast();

            assertThat(pastedTotal.getYDirAdj()).isGreaterThan(label + 1.0f);
            assertThat(pastedTotal.getXDirAdj()).isCloseTo(sourceTotal.getXDirAdj(), within(0.05f));
            assertThat(pastedAmount.getXDirAdj()).isCloseTo(amounts.getFirst().getXDirAdj(), within(0.05f));
            assertThat(pastedAmount.getYDirAdj()).isCloseTo(pastedTotal.getYDirAdj(), within(0.05f));
            assertThat(currency).isGreaterThan(pastedAmount.getYDirAdj() + 1.0f);
            assertThat(text).contains("Bằng chữ: một triệu").doesNotContain("cũ");
        }
    }

    @Test
    void numberingInstancesSharingAListContinueItsCounter() throws Exception {
        String numbering = "<w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>"
                + "<w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"ĐIỀU %1.\"/><w:suff w:val=\"space\"/></w:lvl>"
                + "</w:abstractNum>"
                + "<w:num w:numId=\"2\"><w:abstractNumId w:val=\"0\"/></w:num>"
                + "<w:num w:numId=\"37\"><w:abstractNumId w:val=\"0\"/>"
                + "<w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride></w:num>";
        String body = numbered("37", "ĐỊNH NGHĨA") + numbered("2", "CHỨC NĂNG") + numbered("2", "BẢO MẬT")
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).numbering(numbering).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf))
                    .contains("ĐIỀU 1. ĐỊNH NGHĨA", "ĐIỀU 2. CHỨC NĂNG", "ĐIỀU 3. BẢO MẬT");
        }
    }

    /**
     * A bullet level asking for a font that is not available prints in the
     * paragraph mark's font, as Word printed the "Noto Sans Symbols" bullets
     * of YeuCauTamDungDungChuKySo-CSG-2.docx in Times New Roman.
     */
    @Test
    void bulletInAMissingFontUsesTheParagraphFont() throws Exception {
        String numbering = "<w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>"
                + "<w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"▪\"/><w:pPr><w:ind w:left=\"720\" "
                + "w:hanging=\"360\"/></w:pPr><w:rPr><w:rFonts w:ascii=\"Noto Sans Symbols\" "
                + "w:hAnsi=\"Noto Sans Symbols\"/></w:rPr></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>";
        String times = "<w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/></w:rPr>";
        String body = "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>" + times
                + "</w:pPr><w:r>" + times + "<w:t>Ghi chú</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .bundledFonts(true)
                .systemFonts(false)
                .downloadFonts(false)
                .build();

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(
                new Package(body).numbering(numbering).bytes(), "bullet.docx")).build());

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.MISSING_GLYPH_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            TextPosition bullet = first(glyphs(pdf), "▪");
            assertThat(bullet.getFont().getName()).contains("LiberationSerif");
        }
    }

    /**
     * Word applies no ligatures by default. Carlito, standing in for Calibri,
     * has a "ti" ligature that PDFBox substituted on its own; its glyph
     * extracts as nothing, which turned "creation" into "crea on" in
     * Certificate_Flow_Design.docx and would hide a placeholder such as
     * {{chuc_vu_tieu_de}}.
     */
    @Test
    void textKeepsEveryCharacterWithoutLigatures() throws Exception {
        String calibri = "<w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\"/></w:rPr>";
        String body = "<w:p><w:r>" + calibri + "<w:t>creation {{chuc_vu_tieu_de}} office fifth</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .bundledFonts(true)
                .systemFonts(false)
                .downloadFonts(false)
                .build();

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(
                new Package(body).bytes(), "ligature.docx")).build());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf))
                    .contains("creation {{chuc_vu_tieu_de}} office fifth");
        }
    }

    /**
     * HĐ Cường Quốc.docx ticks boxes with ☒/☐ in MS Gothic and Segoe UI
     * Symbol, and Huong_dan….docx draws → in Cambria: Word's PDF shows them in
     * Segoe UI Symbol. On a server without those fonts the characters come
     * out of the bundled DejaVu Sans instead of turning into '?', while the
     * letters around them keep the run's own font.
     */
    @Test
    void charactersMissingFromTheRunFontUseTheGlyphFallback() throws Exception {
        String times = "<w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/>"
                + "<w:sz w:val=\"24\"/></w:rPr>";
        String gothic = "<w:rPr><w:rFonts w:ascii=\"MS Gothic\" w:eastAsia=\"MS Gothic\" w:hAnsi=\"MS Gothic\"/>"
                + "<w:sz w:val=\"24\"/></w:rPr>";
        String body = "<w:p><w:r>" + gothic + "<w:t>☒</w:t></w:r><w:r>" + times + "<w:t>Hợp đồng</w:t></w:r></w:p>"
                + "<w:p><w:r>" + times + "<w:t>START_DATE → ISSUED ☐ xong</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .bundledFonts(true)
                .systemFonts(false)
                .downloadFonts(false)
                .build();

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(
                new Package(body).bytes(), "symbols.docx")).build());

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.MISSING_GLYPH_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf))
                    .contains("☒Hợp đồng", "START_DATE → ISSUED ☐ xong");

            List<TextPosition> glyphs = glyphs(pdf);
            assertThat(first(glyphs, "☒").getFont().getName()).contains("DejaVuSans");
            // Liberation Serif has its own arrow, so the run keeps it.
            assertThat(first(glyphs, "→").getFont().getName()).contains("LiberationSerif");
            assertThat(first(glyphs, "☐").getFont().getName()).contains("DejaVuSans");
            assertThat(first(glyphs, "H").getFont().getName()).contains("LiberationSerif");
            assertThat(first(glyphs, "I").getFont().getName()).contains("LiberationSerif");
            // The arrow keeps its line: every glyph of the second paragraph shares one baseline.
            assertThat(first(glyphs, "→").getYDirAdj()).isEqualTo(first(glyphs, "I").getYDirAdj());
        }
    }

    /**
     * CSG_HĐ_2026_v2.docx draws its check boxes as inline groups
     * ({@code wp:inline} + {@code wpg:wgp}) holding one 9.4pt square in a
     * 188-unit child space. The group takes its slot in the line like a
     * picture, and the square is drawn inside it.
     */
    @Test
    void inlineGroupTakesItsSlotInTheLineAndIsDrawn() throws Exception {
        String wpg = "http://schemas.microsoft.com/office/word/2010/wordprocessingGroup";
        String group = "<w:r><mc:AlternateContent xmlns:mc=\"" + MC + "\"><mc:Choice Requires=\"wpg\"><w:drawing>"
                + "<wp:inline xmlns:wp=\"" + WP + "\" distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">"
                + "<wp:extent cx=\"119380\" cy=\"119380\"/><wp:docPr id=\"1\" name=\"Group 87\"/>"
                + "<a:graphic xmlns:a=\"" + A + "\"><a:graphicData uri=\"" + wpg + "\">"
                + "<wpg:wgp xmlns:wpg=\"" + wpg + "\" xmlns:wps=\"" + WPS + "\"><wpg:cNvGrpSpPr/>"
                + "<wpg:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"119380\" cy=\"119380\"/>"
                + "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"188\" cy=\"188\"/></a:xfrm></wpg:grpSpPr>"
                + "<wps:wsp><wps:cNvSpPr/><wps:spPr><a:xfrm><a:off x=\"7\" y=\"7\"/><a:ext cx=\"173\" cy=\"173\"/>"
                + "</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/>"
                + "<a:ln w=\"9144\"><a:solidFill><a:srgbClr val=\"000000\"/></a:solidFill></a:ln></wps:spPr>"
                + "<wps:bodyPr/></wps:wsp></wpg:wgp></a:graphicData></a:graphic></wp:inline></w:drawing>"
                + "</mc:Choice><mc:Fallback/></mc:AlternateContent></w:r>";
        String body = "<w:p><w:r><w:t>A</w:t></w:r>" + group + "<w:r><w:t>B</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DocxUnsupportedFeatureDetector.UNSUPPORTED_DRAWING_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Graphics graphics = Graphics.of(pdf.getPage(0));
            List<Rectangle2D> strokes = new ArrayList<>(graphics.strokedRectangles);
            strokes.addAll(graphics.strokedPaths);
            List<TextPosition> glyphs = glyphs(pdf);
            TextPosition a = first(glyphs, "A");
            TextPosition b = first(glyphs, "B");
            float frame = 119380 / 12700.0f;

            assertThat(strokes).hasSize(1);
            Rectangle2D square = strokes.getFirst();
            assertThat(square.getWidth()).isCloseTo(173 * frame / 188, within(0.2));
            // The square sits in the slot between A and B, which is the frame wide.
            assertThat((float) square.getMinX()).isGreaterThan(a.getXDirAdj() + a.getWidthDirAdj());
            assertThat(b.getXDirAdj() - (a.getXDirAdj() + a.getWidthDirAdj())).isCloseTo(frame, within(0.1f));
            // Its bottom rests on the baseline (PDF y grows upwards).
            float baseline = pdf.getPage(0).getMediaBox().getHeight() - a.getYDirAdj();
            assertThat((float) square.getMinY()).isCloseTo(baseline + 7 * frame / 188, within(0.3f));
        }
    }

    /**
     * hd-hkd.docx sets an empty paragraph in "Arial MT", a font no machine
     * has, whose font table entry names {@code w:altName="Arial"}. Word lays
     * it out in Arial: at 12pt and 1.5 lines the paragraph is 20.7pt high,
     * where the default Noto Sans made it 24.5pt.
     */
    @Test
    void missingFontUsesTheFontTableAlternative() throws Exception {
        String arialMt = "<w:rPr><w:rFonts w:ascii=\"Arial MT\" w:hAnsi=\"Arial MT\"/><w:sz w:val=\"24\"/></w:rPr>";
        String paragraph = "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"360\" w:lineRule=\"auto\"/>"
                + arialMt + "</w:pPr><w:r>" + arialMt + "<w:t>Dòng</w:t></w:r></w:p>";
        String body = paragraph + paragraph + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";
        String fontTable = "<w:font w:name=\"Arial MT\"><w:altName w:val=\"Arial\"/><w:charset w:val=\"01\"/>"
                + "<w:family w:val=\"swiss\"/><w:pitch w:val=\"variable\"/></w:font>";
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .bundledFonts(true)
                .systemFonts(false)
                .downloadFonts(false)
                .build();

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(
                new Package(body).fontTable(fontTable).bytes(), "alt-name.docx")).build());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            List<Float> baselines = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals("D"))
                    .map(TextPosition::getYDirAdj)
                    .toList();

            assertThat(baselines).hasSize(2);
            // Arial: (1854 + 434 + 67) / 2048 x 12pt x 1.5.
            assertThat(baselines.get(1) - baselines.get(0)).isCloseTo(20.70f, within(0.05f));
            assertThat(glyphs.getFirst().getFont().getName()).contains("LiberationSans");
        }
    }

    /**
     * A continuous two-column section fills its first column, then the
     * second one from the same top on the same page; a column break jumps to
     * the next column. hd-hkd.docx puts its signature block in the wide
     * second column of an unequal pair with a column break; treating that
     * break as a page break cost the contract a page.
     */
    @Test
    void columnsAreFilledOneAfterAnotherOnThePage() throws Exception {
        String line = "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr>"
                + "<w:r><w:t>Dòng</w:t></w:r></w:p>";
        String intro = "<w:p><w:r><w:t>Mở đầu</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr></w:pPr></w:p>";
        String twoColumns = "<w:p><w:r><w:t>Cột một</w:t></w:r></w:p>"
                + "<w:p><w:r><w:br w:type=\"column\"/><w:t>Cột hai</w:t></w:r></w:p>"
                + line.repeat(3)
                + "<w:p><w:pPr><w:sectPr><w:type w:val=\"continuous\"/>" + SECTION_GEOMETRY
                + "<w:cols w:num=\"2\" w:space=\"720\"/></w:sectPr></w:pPr></w:p>";
        String body = intro + twoColumns + "<w:p><w:r><w:t>Hết</w:t></w:r></w:p>"
                + "<w:sectPr><w:type w:val=\"continuous\"/>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
            List<TextPosition> glyphs = glyphs(pdf);
            TextPosition first = first(glyphs, "C");
            TextPosition second = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals("C"))
                    .skip(1)
                    .findFirst()
                    .orElseThrow();
            // Text width 451.3pt less a 36pt gap, halved: the second column starts 243.6pt further right.
            float text = 11909 / 20.0f - 144.0f;
            assertThat(first.getXDirAdj()).isCloseTo(TEXT_LEFT, within(0.5f));
            assertThat(second.getXDirAdj() - first.getXDirAdj()).isCloseTo((text - 36.0f) / 2 + 36.0f, within(0.5f));
            // Both columns start at the same height.
            assertThat(second.getYDirAdj()).isCloseTo(first.getYDirAdj(), within(0.5f));
            // The next section starts below the longest column.
            float lastLine = glyphs.stream().filter(glyph -> glyph.getUnicode().equals("D"))
                    .map(TextPosition::getYDirAdj).max(Float::compare).orElseThrow();
            assertThat(first(glyphs, "H").getYDirAdj()).isGreaterThan(lastLine);
        }
    }

    /**
     * hd_dongduong_cn.docx fills page 3 down to a "Confidential 3/9" line
     * and then has an empty paragraph carrying a next-page section break.
     * It does not fit, and Word does not give it a page of its own: the next
     * section starts on page 4.
     */
    @Test
    void emptySectionBreakParagraphThatDoesNotFitAddsNoPage() throws Exception {
        String exact = "<w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"480\" w:lineRule=\"exact\"/>";
        // 29 lines of 24pt fill the 697.7pt text height; the section break line is the 30th.
        String line = "<w:p>" + exact + "</w:pPr><w:r><w:t>Dòng</w:t></w:r></w:p>";
        String body = line.repeat(29)
                + "<w:p>" + exact + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr></w:pPr></w:p>"
                + "<w:p><w:r><w:t>Điều khoản chung</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(2);
            assertThat(stripper.getText(pdf)).contains("Điều khoản chung");
        }
    }

    /**
     * hd-hkd.docx opens a shaded header cell with {@code w:br
     * w:type="page"}; Word's PDF shows neither a new page nor an empty line.
     */
    @Test
    void pageBreakInsideATableCellIsIgnored() throws Exception {
        float[] withBreak = cellTextAndNextParagraph("<w:r><w:br w:type=\"page\"/></w:r>");
        float[] without = cellTextAndNextParagraph("");

        assertThat(withBreak[0]).isEqualTo(1.0f);
        assertThat(withBreak[1]).isCloseTo(without[1], within(0.01f));
        assertThat(withBreak[2]).isCloseTo(without[2], within(0.01f));
    }

    /** Page count, baseline of the cell text and of the paragraph after the table. */
    private static float[] cellTextAndNextParagraph(String before) throws Exception {
        String body = "<w:tbl><w:tblGrid><w:gridCol w:w=\"4000\"/></w:tblGrid><w:tr><w:tc>"
                + "<w:tcPr><w:tcW w:w=\"4000\" w:type=\"dxa\"/></w:tcPr><w:p>" + before
                + "<w:r><w:t>Ô</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:t>Sau</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        try (PDDocument pdf = Loader.loadPDF(render(new Package(body).bytes()).output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            return new float[]{pdf.getNumberOfPages(), first(glyphs, "Ô").getYDirAdj(), first(glyphs, "S").getYDirAdj()};
        }
    }

    /**
     * hd-hkd.docx ends a section with an empty Heading 2 paragraph that
     * carries the section break; its "5." is not in Word's PDF.
     */
    @Test
    void emptySectionBreakParagraphShowsNoNumber() throws Exception {
        String numbering = "<w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"5\"/>"
                + "<w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%1.\"/><w:lvlJc w:val=\"left\"/></w:lvl>"
                + "</w:abstractNum><w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>";
        String body = "<w:tbl><w:tblGrid><w:gridCol w:w=\"4000\"/></w:tblGrid><w:tr><w:tc>"
                + "<w:tcPr><w:tcW w:w=\"4000\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t>Trước</w:t></w:r></w:p>"
                + "</w:tc></w:tr></w:tbl>"
                + "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>"
                + "<w:sectPr><w:type w:val=\"continuous\"/>" + SECTION_GEOMETRY + "</w:sectPr></w:pPr></w:p>"
                + "<w:p><w:r><w:t>Sau</w:t></w:r></w:p>"
                + "<w:sectPr><w:type w:val=\"continuous\"/>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).numbering(numbering).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("Trước", "Sau").doesNotContain("5.");
        }
    }

    /**
     * HĐ Cường Quốc.docx numbers its parts "Phần %1." in a Heading 4 that
     * carries w:caps, and Word prints the label in capitals like the heading:
     * "PHẦN 1. CÁC ĐIỀU KHOẢN CHUNG".
     */
    @Test
    void numberingLabelFollowsTheParagraphCaps() throws Exception {
        String numbering = "<w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>"
                + "<w:numFmt w:val=\"decimal\"/><w:suff w:val=\"space\"/><w:lvlText w:val=\"Phần %1.\"/>"
                + "<w:lvlJc w:val=\"left\"/></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>";
        String body = "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>"
                + "<w:rPr><w:caps/></w:rPr></w:pPr><w:r><w:rPr><w:caps/></w:rPr>"
                + "<w:t>Các điều khoản chung</w:t></w:r></w:p>"
                + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = FiscaPdfMaker.createRenderer().render(RenderRequest.builder(InputDocument.of(
                new Package(body).numbering(numbering).bytes(), "caps-label.docx")).build());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("PHẦN 1. CÁC ĐIỀU KHOẢN CHUNG");
        }
    }

    /**
     * The footer of Huong_dan….docx is "Trang " followed by a PAGE field of
     * begin, instrText and end only — no separate, no stored result. Word
     * computes it anyway and numbers every page.
     */
    @Test
    void pageFieldWithoutAStoredResultIsStillNumbered() throws Exception {
        String footer = "<w:p><w:r><w:t xml:space=\"preserve\">Trang </w:t>"
                + "<w:fldChar w:fldCharType=\"begin\"/><w:instrText xml:space=\"preserve\"> PAGE </w:instrText>"
                + "<w:fldChar w:fldCharType=\"end\"/></w:r></w:p>";
        String body = "<w:p><w:r><w:t>Một</w:t></w:r><w:r><w:br w:type=\"page\"/></w:r><w:r><w:t>Hai</w:t></w:r></w:p>"
                + "<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter\"/>"
                + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = FiscaPdfMaker.createRenderer().render(RenderRequest.builder(InputDocument.of(
                new Package(body).footer("rIdFooter", "footer1.xml", footer).bytes(), "page-field.docx")).build());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(2);
            stripper.setEndPage(2);
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);
            assertThat(stripper.getText(pdf)).contains("Trang 2");
        }
    }

    /**
     * The contact line of gxn-hkd.docx: Word fills dot-leader tabs with
     * whole dots on a 3pt grid counted from the page edge (not the 50.4pt
     * margin), ending by the tab stop. Word's PDF has 37 dots from 132pt,
     * 22 from 246pt, none for the plain stop and 69 from 345pt. A right tab
     * fills only up to the text it aligns.
     */
    @Test
    void dotLeadersFillTabsOnAGridFromThePageEdge() throws Exception {
        String font = "<w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/>"
                + "<w:sz w:val=\"24\"/></w:rPr>";
        String tab = "<w:r>" + font + "<w:tab/></w:r>";
        String body = "<w:p><w:pPr><w:tabs>"
                + "<w:tab w:val=\"left\" w:leader=\"dot\" w:pos=\"3870\"/>"
                + "<w:tab w:val=\"left\" w:leader=\"dot\" w:pos=\"5245\"/>"
                + "<w:tab w:val=\"left\" w:pos=\"5313\"/>"
                + "<w:tab w:val=\"left\" w:leader=\"dot\" w:pos=\"10080\"/>"
                + "</w:tabs><w:ind w:firstLine=\"547\"/></w:pPr>"
                + "<w:r>" + font + "<w:t>Điện thoại:</w:t></w:r>" + tab + tab + tab
                + "<w:r>" + font + "<w:t>Email</w:t></w:r>" + tab + "</w:p>"
                + "<w:p><w:pPr><w:tabs><w:tab w:val=\"right\" w:leader=\"dot\" w:pos=\"9000\"/></w:tabs></w:pPr>"
                + "<w:r>" + font + "<w:t>Chương 1</w:t></w:r>" + tab
                + "<w:r>" + font + "<w:t>15</w:t></w:r></w:p>"
                + "<w:sectPr><w:pgSz w:w=\"11909\" w:h=\"16834\"/>"
                + "<w:pgMar w:top=\"720\" w:right=\"720\" w:bottom=\"720\" w:left=\"1008\" "
                + "w:header=\"144\" w:footer=\"144\" w:gutter=\"0\"/></w:sectPr>";
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .bundledFonts(true)
                .systemFonts(false)
                .downloadFonts(false)
                .build();

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(
                new Package(body).bytes(), "leader.docx")).build());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            float contactLine = first(glyphs, "Đ").getYDirAdj();
            List<List<Float>> runs = new ArrayList<>();
            List<Float> run = null;

            for (TextPosition glyph : glyphs) {
                if (glyph.getUnicode().equals(".") && Math.abs(glyph.getYDirAdj() - contactLine) < 1.0f) {
                    if (run == null || glyph.getXDirAdj() - run.getLast() > 3.5f) {
                        run = new ArrayList<>();
                        runs.add(run);
                    }

                    run.add(glyph.getXDirAdj());
                }
            }

            assertThat(runs).extracting(List::size).containsExactly(37, 22, 69);
            assertThat(runs.get(0).getFirst()).isCloseTo(132.0f, within(0.1f));
            assertThat(runs.get(1).getFirst()).isCloseTo(246.0f, within(0.1f));
            assertThat(runs.get(2).getFirst()).isCloseTo(345.0f, within(0.1f));
            assertThat(runs.get(2).getLast() + 3.0f).isLessThanOrEqualTo(50.4f + 504.0f);
            assertThat(new PDFTextStripper().getText(pdf)).contains("Email");

            TextPosition pageNumber = glyphs.get(glyphs.indexOf(first(glyphs, "5")) - 1);
            float lastDot = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals(".")
                            && Math.abs(glyph.getYDirAdj() - pageNumber.getYDirAdj()) < 1.0f)
                    .map(TextPosition::getXDirAdj)
                    .max(Float::compare)
                    .orElseThrow();
            assertThat(lastDot + 3.0f).isLessThanOrEqualTo(pageNumber.getXDirAdj() + 0.05f)
                    .isGreaterThan(pageNumber.getXDirAdj() - 3.0f);
        }
    }

    @Test
    void doubleCellBorderTakesThreeLineWidths() throws Exception {
        String border = "w:val=\"double\" w:sz=\"4\" w:space=\"0\" w:color=\"auto\"/>";
        String row = "<w:tr><w:trPr><w:trHeight w:val=\"400\"/></w:trPr>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"9029\" w:type=\"dxa\"/></w:tcPr>%s</w:tc></w:tr>";
        String body = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/><w:tblBorders>"
                + "<w:top " + border + "<w:bottom " + border + "</w:tblBorders></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"9029\"/></w:tblGrid>" + row.formatted(paragraph("Alpha")) + "</w:tbl>"
                + paragraph("Bravo") + "<w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        RenderResult result = render(new Package(body).bytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);

            // 20 pt row plus a 1.5 pt band above and below.
            assertThat(first(glyphs, "B").getYDirAdj() - first(glyphs, "A").getYDirAdj())
                    .isCloseTo(20.0f + 1.5f, within(0.05f));
            // Two 0.5 pt lines per double border.
            assertThat(Graphics.of(pdf.getPage(0)).thinFills).isEqualTo(4);
        }
    }

    @Test
    void emptyParagraphAfterNestedTableAtCellEndTakesNoSpace() throws Exception {
        String nested = "<w:tbl><w:tblPr><w:tblW w:w=\"4000\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"4000\"/></w:tblGrid><w:tr><w:tc>"
                + "<w:tcPr><w:tcW w:w=\"4000\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Nested") + "</w:tc></w:tr></w:tbl>";
        String outer = "<w:tbl><w:tblPr><w:tblW w:w=\"9029\" w:type=\"dxa\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"9029\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"9029\" w:type=\"dxa\"/></w:tcPr>%s</w:tc></w:tr>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"9029\" w:type=\"dxa\"/></w:tcPr>" + paragraph("Xong")
                + "</w:tc></w:tr></w:tbl><w:p/><w:sectPr>" + SECTION_GEOMETRY + "</w:sectPr>";

        float withEmpty = gapBetween(render(new Package(outer.formatted(nested + "<w:p/>")).bytes()));
        float withText = gapBetween(render(new Package(outer.formatted(nested + paragraph("Z"))).bytes()));

        // The trailing empty paragraph adds nothing; a paragraph with text adds its line.
        assertThat(withText - withEmpty).isGreaterThan(8.0f);
        assertThat(withEmpty).isLessThan(withText);
    }

    private static String numbered(String numId, String text) {
        return "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"" + numId + "\"/></w:numPr></w:pPr>"
                + "<w:r><w:t>" + text + "</w:t></w:r></w:p>";
    }

    private static String indentedParagraph(String justification, int rightIndent, String text) {
        return "<w:p><w:pPr><w:jc w:val=\"" + justification + "\"/><w:ind w:right=\"" + rightIndent + "\"/></w:pPr>"
                + "<w:r><w:t xml:space=\"preserve\">" + text + "</w:t></w:r></w:p>";
    }

    /** Distance between the baselines of the first glyph of the first and last line. */
    private static float gapBetween(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            return glyphs.getLast().getYDirAdj() - glyphs.getFirst().getYDirAdj();
        }
    }

    private static float lineWidth(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf);
            TextPosition last = glyphs.getLast();
            return last.getXDirAdj() + last.getWidthDirAdj() - glyphs.getFirst().getXDirAdj();
        }
    }

    private static long lineCount(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return glyphs(pdf).stream().map(glyph -> Math.round(glyph.getYDirAdj())).distinct().count();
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
        private final List<Rectangle2D> strokedPaths = new ArrayList<>();
        private final List<Float> strokedPathWidths = new ArrayList<>();
        private int strokedLines;
        private int thinFills;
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
                strokedPaths.add(path.getBounds2D());
                strokedPathWidths.add(getGraphicsState().getLineWidth());
            }

            endPath();
        }

        @Override
        public void fillPath(int windingRule) {
            Rectangle2D bounds = path.getBounds2D();

            if (bounds.getHeight() < 0.6 && bounds.getWidth() > 2.0) {
                thinFills++;
            }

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

        Package numbering(String content) {
            relationships.append("<Relationship Id=\"rIdNumbering\" Type=\"http://schemas.openxmlformats.org/")
                    .append("officeDocument/2006/relationships/numbering\" Target=\"numbering.xml\"/>");
            overrides.append("<Override PartName=\"/word/numbering.xml\" ContentType=\"application/")
                    .append("vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>");
            parts.put("word/numbering.xml", xml("<w:numbering " + W + ">" + content + "</w:numbering>"));
            return this;
        }

        Package fontTable(String content) {
            relationships.append("<Relationship Id=\"rIdFontTable\" Type=\"http://schemas.openxmlformats.org/")
                    .append("officeDocument/2006/relationships/fontTable\" Target=\"fontTable.xml\"/>");
            overrides.append("<Override PartName=\"/word/fontTable.xml\" ContentType=\"application/")
                    .append("vnd.openxmlformats-officedocument.wordprocessingml.fontTable+xml\"/>");
            parts.put("word/fontTable.xml", xml("<w:fonts " + W + ">" + content + "</w:fonts>"));
            return this;
        }

        Package styles(String content) {
            relationships.append("<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/")
                    .append("officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>");
            overrides.append("<Override PartName=\"/word/styles.xml\" ContentType=\"application/")
                    .append("vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>");
            parts.put("word/styles.xml", xml("<w:styles " + W + ">" + content + "</w:styles>"));
            return this;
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
