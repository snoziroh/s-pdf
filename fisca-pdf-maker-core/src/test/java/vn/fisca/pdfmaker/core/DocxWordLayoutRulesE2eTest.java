package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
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
 * Layout rules measured on a PDF that Microsoft Word exported from a real
 * one-page resume built from tables, Aptos theme fonts, bullets and borders.
 * The document here reproduces that structure with synthetic text; expected
 * positions are the values Word produced, in points from the page top.
 */
class DocxWordLayoutRulesE2eTest {

    private static final float PAGE_HEIGHT = 792.0f;
    private static final float APTOS_ASCENT = 1923.0f / 2048.0f;
    private static final float APTOS_DESCENT = 577.0f / 2048.0f;
    private static final float SYMBOL_ASCENT = 2059.0f / 2048.0f;
    private static final float CELL_TEXT_LEFT = 72.0f + 5.4f;

    private static final String SUMMARY = "Kỹ sư phần mềm với nhiều năm kinh nghiệm phát triển hệ thống "
            + "backend và frontend, thiết kế giao diện, tối ưu hiệu năng API và xây dựng quy trình "
            + "triển khai tự động cho các dự án doanh nghiệp quy mô vừa và lớn tại Việt Nam.";

    private static PDDocument pdf;
    private static List<TextPosition> glyphs;
    private static List<Rectangle2D> fills;

    @BeforeAll
    static void render() throws Exception {
        RenderResult result = FiscaPdfMaker.createRenderer().render(RenderRequest.builder(
                InputDocument.of(resume(experienceBullets(1)))
        ).build());

        // Aptos is not bundled and tests run without installed fonts or downloads.
        assertThat(result.warnings()).extracting(RenderWarning::code)
                .containsOnly(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        pdf = Loader.loadPDF(result.output());
        glyphs = glyphs(pdf, 1);
        fills = fills(pdf.getPage(0));
    }

    @Test
    void placesTableCellTextWithNegativeIndentOnTheFirstBaseline() {
        TextPosition name = find("MẪU VĂN");

        assertThat(name.getFont().getName()).contains("Bold");
        assertThat(name.getFontSizeInPt()).isCloseTo(12.0f, within(0.01f));
        // Word: 83.28 / 72.28
        assertThat(name.getYDirAdj()).isCloseTo(72.0f + 12.0f * APTOS_ASCENT, within(0.3f));
        assertThat(name.getXDirAdj()).isCloseTo(CELL_TEXT_LEFT - 5.2f, within(0.3f));
    }

    @Test
    void underlinesHyperlinkStyleAndAlignsItRight() {
        TextPosition email = find("mau@example.com");
        float baseline = email.getYDirAdj();

        // Word: baseline 80.53, underline 0.25 pt thick about 0.5 pt below
        assertThat(baseline).isCloseTo(72.0f + 9.0f * APTOS_ASCENT, within(0.3f));
        assertThat(fills).anySatisfy(fill -> {
            assertThat((float) fill.getHeight()).isCloseTo(0.25f, within(0.05f));
            assertThat((float) (PAGE_HEIGHT - fill.getMaxY())).isCloseTo(baseline + 0.44f, within(0.3f));
            assertThat((float) fill.getMaxX()).isCloseTo(534.1f, within(0.6f));
        });
    }

    @Test
    void justifiesBodyTextWithAptosLinePitch() {
        List<List<TextPosition>> lines = lines("Kỹ sư phần mềm", "Việt Nam.");

        assertThat(lines).hasSizeGreaterThanOrEqualTo(3);
        // Word: first baseline 95.53 below a 14.65 pt name row
        assertThat(lines.getFirst().getFirst().getYDirAdj()).isCloseTo(
                72.0f + 12.0f * (APTOS_ASCENT + APTOS_DESCENT) + 9.5f * APTOS_ASCENT,
                within(0.3f));

        for (int index = 0; index < lines.size(); index++) {
            List<TextPosition> line = lines.get(index);
            assertThat(line.getFirst().getFontSize()).isCloseTo(9.5f, within(0.01f));
            assertThat(line.getFirst().getXDirAdj()).isCloseTo(72.0f, within(0.5f));

            if (index > 0) {
                // Word: 11.50 to 11.75 between lines
                assertThat(line.getFirst().getYDirAdj() - lines.get(index - 1).getFirst().getYDirAdj())
                        .isCloseTo(9.5f * (APTOS_ASCENT + APTOS_DESCENT), within(0.05f));
            }

            if (index < lines.size() - 1) {
                assertThat(lastInkEnd(line)).isCloseTo(540.0f, within(0.3f));
            }
        }
    }

    @Test
    void usesLargerOfSpaceAfterAndBeforeAndDrawsBottomBorder() {
        List<List<TextPosition>> summary = lines("Kỹ sư phần mềm", "Việt Nam.");
        float lastSummaryBaseline = summary.getLast().getFirst().getYDirAdj();
        TextPosition heading = find("KỸ NĂNG");
        float headingBaseline = heading.getYDirAdj();

        // Word: 163.30 after a last summary line at 142.05 (max(8, 6) pt gap)
        assertThat(headingBaseline).isCloseTo(
                lastSummaryBaseline + 9.5f * APTOS_DESCENT + 8.0f + 11.0f * APTOS_ASCENT,
                within(0.3f));

        Rectangle2D border = fills.stream()
                .filter(fill -> Math.abs(fill.getHeight() - 0.5f) < 0.05f)
                .filter(fill -> PAGE_HEIGHT - fill.getMaxY() > headingBaseline)
                .min((first, second) -> Double.compare(second.getMaxY(), first.getMaxY()))
                .orElseThrow();

        // Word: border 167.05..167.55, from 70.53 to 541.73
        assertThat((float) (PAGE_HEIGHT - border.getMaxY()))
                .isCloseTo(headingBaseline + 11.0f * APTOS_DESCENT + 0.8f, within(0.3f));
        assertThat((float) border.getMinX()).isCloseTo(70.5f, within(0.5f));
        assertThat((float) border.getMaxX()).isCloseTo(541.7f, within(0.5f));

        TextPosition label = find("NGÔN NGỮ:");
        // Word: 182.55, the table starts 6 pt below the border
        assertThat(label.getYDirAdj()).isCloseTo(
                (float) (PAGE_HEIGHT - border.getMinY()) + 6.0f + 9.5f * APTOS_ASCENT,
                within(0.3f));
    }

    @Test
    void appliesNormalLineSpacingOverTableStyleAndPlacesBulletsOnHangingIndent() {
        TextPosition label = find("NGÔN NGỮ:");
        TextPosition firstItem = find("CSS");
        TextPosition secondItem = find("HTML");
        TextPosition bullet = glyphs.stream()
                .filter(glyph -> glyph.getUnicode().equals("•"))
                .filter(glyph -> Math.abs(glyph.getYDirAdj() - firstItem.getYDirAdj()) < 0.5f)
                .findFirst()
                .orElseThrow();

        // Word: 195.58 - 182.55 = 13.03 (Normal line 259 adds space below the label)
        assertThat(firstItem.getYDirAdj() - label.getYDirAdj()).isCloseTo(
                9.5f * APTOS_DESCENT + 9.5f * (APTOS_ASCENT + APTOS_DESCENT) * (259.0f / 240.0f - 1.0f)
                        + 9.5f * SYMBOL_ASCENT,
                within(0.3f));
        // Word: 12.25 between bullets; the Symbol bullet raises the ascent
        assertThat(secondItem.getYDirAdj() - firstItem.getYDirAdj())
                .isCloseTo(9.5f * (SYMBOL_ASCENT + APTOS_DESCENT), within(0.1f));
        // Word: bullet at 95.55, text at 113.55
        assertThat(bullet.getXDirAdj()).isCloseTo(CELL_TEXT_LEFT + 18.0f, within(0.4f));
        assertThat(firstItem.getXDirAdj()).isCloseTo(CELL_TEXT_LEFT + 36.0f, within(0.4f));
    }

    @Test
    void keepsRunFormattingInsideJustifiedTableBullets() {
        TextPosition bold = find("Swagger");
        TextPosition regular = find("để phối hợp");

        assertThat(bold.getFont().getName()).contains("Bold");
        assertThat(regular.getFont().getName()).doesNotContain("Bold");

        List<List<TextPosition>> item = lines("Dự án mẫu số 1", "kiểm thử.");
        assertThat(item).hasSizeGreaterThanOrEqualTo(2);

        for (int index = 1; index < item.size(); index++) {
            assertThat(item.get(index).getFirst().getXDirAdj()).isCloseTo(CELL_TEXT_LEFT + 36.0f, within(0.4f));
        }

        for (int index = 0; index < item.size() - 1; index++) {
            // Cell content right edge: 72 + 467.5 - 5.4
            assertThat(lastInkEnd(item.get(index))).isCloseTo(534.1f, within(0.3f));
        }
    }

    @Test
    void splitsLongTableRowAcrossPagesWithoutLosingLines() throws Exception {
        RenderResult result = FiscaPdfMaker.createRenderer().render(RenderRequest.builder(
                InputDocument.of(resume(experienceBullets(40)))
        ).build());

        try (PDDocument document = Loader.loadPDF(result.output())) {
            assertThat(document.getNumberOfPages()).isGreaterThanOrEqualTo(2);

            String text = new PDFTextStripper().getText(document).replaceAll("\\s+", " ");

            for (int index = 1; index <= 40; index++) {
                assertThat(text).contains("Dự án mẫu số " + index + ":");
            }

            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                assertThat(glyphs(document, page)).allSatisfy(glyph ->
                        assertThat(glyph.getYDirAdj()).isBetween(72.0f, PAGE_HEIGHT - 72.0f));
            }

            List<TextPosition> second = glyphs(document, 2);
            float firstBaseline = (float) second.stream().mapToDouble(TextPosition::getYDirAdj).min().orElseThrow();
            assertThat(firstBaseline).isLessThan(72.0f + 14.0f);
        }
    }

    private static TextPosition find(String text) {
        StringBuilder joined = new StringBuilder();
        List<Integer> owners = new ArrayList<>();

        for (int index = 0; index < glyphs.size(); index++) {
            String unicode = glyphs.get(index).getUnicode();
            joined.append(unicode);

            for (int count = 0; count < unicode.length(); count++) {
                owners.add(index);
            }
        }

        int start = joined.indexOf(text);
        assertThat(start).as("glyphs of %s", text).isNotNegative();
        return glyphs.get(owners.get(start));
    }

    /** Lines from the one starting with {@code first} to the one containing {@code last}. */
    private static List<List<TextPosition>> lines(String first, String last) {
        TextPosition start = find(first);
        TextPosition end = find(last);
        Map<Float, List<TextPosition>> byBaseline = new LinkedHashMap<>();

        for (TextPosition glyph : glyphs) {
            if (glyph.getYDirAdj() >= start.getYDirAdj() - 0.1f
                    && glyph.getYDirAdj() <= end.getYDirAdj() + 0.1f
                    && glyph.getXDirAdj() >= start.getXDirAdj() - 40.0f) {
                byBaseline.computeIfAbsent(glyph.getYDirAdj(), ignored -> new ArrayList<>()).add(glyph);
            }
        }

        List<List<TextPosition>> result = new ArrayList<>(byBaseline.values());
        result.forEach(line -> line.sort((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj())));
        result.removeIf(line -> line.stream().allMatch(glyph -> glyph.getUnicode().equals("•")));
        result.sort((a, b) -> Float.compare(a.getFirst().getYDirAdj(), b.getFirst().getYDirAdj()));
        return result;
    }

    private static float lastInkEnd(List<TextPosition> line) {
        for (int index = line.size() - 1; index >= 0; index--) {
            TextPosition glyph = line.get(index);

            if (!glyph.getUnicode().isBlank()) {
                return glyph.getXDirAdj() + glyph.getWidthDirAdj();
            }
        }

        throw new AssertionError("blank line");
    }

    private static List<TextPosition> glyphs(PDDocument document, int page) throws IOException {
        List<TextPosition> result = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void processTextPosition(TextPosition text) {
                result.add(text);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(document);
        return result;
    }

    private static List<Rectangle2D> fills(PDPage page) throws IOException {
        List<Rectangle2D> result = new ArrayList<>();

        new PDFGraphicsStreamEngine(page) {
            private final GeneralPath path = new GeneralPath();

            @Override
            public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
                path.moveTo(p0.getX(), p0.getY());
                path.lineTo(p1.getX(), p1.getY());
                path.lineTo(p2.getX(), p2.getY());
                path.lineTo(p3.getX(), p3.getY());
                path.closePath();
            }

            @Override
            public void fillPath(int windingRule) {
                result.add(path.getBounds2D());
                path.reset();
            }

            @Override
            public void drawImage(PDImage image) {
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
            }

            @Override
            public void strokePath() {
                path.reset();
            }

            @Override
            public void fillAndStrokePath(int windingRule) {
                fillPath(windingRule);
            }

            @Override
            public void shadingFill(COSName shadingName) {
            }

            private void run() throws IOException {
                processPage(getPage());
            }
        }.run();

        return result;
    }

    private static String experienceBullets(int count) {
        StringBuilder bullets = new StringBuilder();

        for (int index = 1; index <= count; index++) {
            bullets.append("""
                    <w:p><w:pPr><w:pStyle w:val="ListParagraph"/><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr>
                    <w:spacing w:line="240" w:lineRule="auto"/><w:jc w:val="both"/><w:rPr><w:sz w:val="19"/></w:rPr></w:pPr>
                    <w:r><w:rPr><w:b/><w:sz w:val="19"/></w:rPr><w:t>Dự án mẫu số %d</w:t></w:r>
                    <w:r><w:rPr><w:sz w:val="19"/></w:rPr><w:t xml:space="preserve">: Phân tích và thiết kế các chức năng của hệ thống, tạo mockup giao diện, sử dụng </w:t></w:r>
                    <w:r><w:rPr><w:b/><w:sz w:val="19"/></w:rPr><w:t>Swagger</w:t></w:r>
                    <w:r><w:rPr><w:sz w:val="19"/></w:rPr><w:t xml:space="preserve"> để phối hợp với nhóm giao diện, bảo đảm hệ thống vận hành ổn định và dễ kiểm thử.</w:t></w:r>
                    </w:p>
                    """.formatted(index));
        }

        return bullets.toString();
    }

    private static byte[] resume(String experience) throws IOException {
        String w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"";
        String noBorders = """
                <w:tblBorders><w:top w:val="none" w:sz="0" w:space="0" w:color="auto"/>
                <w:left w:val="none" w:sz="0" w:space="0" w:color="auto"/>
                <w:bottom w:val="none" w:sz="0" w:space="0" w:color="auto"/>
                <w:right w:val="none" w:sz="0" w:space="0" w:color="auto"/>
                <w:insideH w:val="none" w:sz="0" w:space="0" w:color="auto"/>
                <w:insideV w:val="none" w:sz="0" w:space="0" w:color="auto"/></w:tblBorders>""";
        String heading = """
                <w:p><w:pPr><w:pBdr><w:bottom w:val="single" w:sz="4" w:space="1" w:color="auto"/></w:pBdr>
                <w:spacing w:before="120" w:after="120" w:line="240" w:lineRule="auto"/></w:pPr>
                <w:r><w:rPr><w:b/></w:rPr><w:t>%s</w:t></w:r></w:p>""";
        String bullet = """
                <w:p><w:pPr><w:pStyle w:val="ListParagraph"/><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr>
                <w:spacing w:line="240" w:lineRule="auto"/><w:rPr><w:sz w:val="19"/></w:rPr></w:pPr>
                <w:r><w:rPr><w:sz w:val="19"/></w:rPr><w:t>%s</w:t></w:r></w:p>""";
        String cell = "<w:tc><w:tcPr><w:tcW w:w=\"%d\" w:type=\"dxa\"/></w:tcPr>%s</w:tc>";

        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document %s><w:body>
                <w:tbl><w:tblPr><w:tblStyle w:val="TableGrid"/><w:tblW w:w="0" w:type="auto"/>%s</w:tblPr>
                <w:tblGrid><w:gridCol w:w="3114"/><w:gridCol w:w="6236"/></w:tblGrid>
                <w:tr>%s%s</w:tr></w:tbl>
                <w:p><w:pPr><w:spacing w:line="240" w:lineRule="auto"/><w:jc w:val="both"/></w:pPr>
                <w:r><w:rPr><w:sz w:val="19"/></w:rPr><w:t>%s</w:t></w:r></w:p>
                %s
                <w:tbl><w:tblPr><w:tblStyle w:val="TableGrid"/><w:tblW w:w="0" w:type="auto"/>%s</w:tblPr>
                <w:tblGrid><w:gridCol w:w="2593"/><w:gridCol w:w="2238"/><w:gridCol w:w="2248"/><w:gridCol w:w="2281"/></w:tblGrid>
                <w:tr><w:trPr><w:trHeight w:val="1102"/></w:trPr>%s%s%s%s</w:tr></w:tbl>
                %s
                <w:tbl><w:tblPr><w:tblStyle w:val="TableGrid"/><w:tblW w:w="0" w:type="auto"/>%s</w:tblPr>
                <w:tblGrid><w:gridCol w:w="9350"/></w:tblGrid><w:tr>%s</w:tr></w:tbl>
                <w:p/>
                <w:sectPr><w:pgSz w:w="12240" w:h="15840"/>
                <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="720" w:footer="720" w:gutter="0"/></w:sectPr>
                </w:body></w:document>""".formatted(
                w,
                noBorders,
                cell.formatted(3114, """
                        <w:p><w:pPr><w:spacing w:line="240" w:lineRule="auto"/><w:ind w:left="-104"/></w:pPr>
                        <w:r><w:rPr><w:b/><w:sz w:val="24"/></w:rPr><w:t>MẪU VĂN BẢN</w:t></w:r></w:p>"""),
                cell.formatted(6236, """
                        <w:p><w:pPr><w:spacing w:line="240" w:lineRule="auto"/><w:jc w:val="right"/></w:pPr>
                        <w:hyperlink r:id="rIdMail"><w:r><w:rPr><w:rStyle w:val="Hyperlink"/><w:sz w:val="18"/></w:rPr>
                        <w:t>mau@example.com</w:t></w:r></w:hyperlink></w:p>"""),
                SUMMARY,
                heading.formatted("KỸ NĂNG"),
                noBorders,
                cell.formatted(2337, """
                        <w:p><w:r><w:rPr><w:b/><w:sz w:val="19"/></w:rPr><w:t xml:space="preserve">NGÔN NGỮ: </w:t></w:r></w:p>"""
                        + bullet.formatted("CSS") + bullet.formatted("HTML")),
                cell.formatted(2337, "<w:p><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:t>KHUNG:</w:t></w:r></w:p>"),
                cell.formatted(2338, "<w:p><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:t>CÔNG CỤ:</w:t></w:r></w:p>"),
                cell.formatted(2338, "<w:p><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:t>DỮ LIỆU:</w:t></w:r></w:p>"),
                heading.formatted("KINH NGHIỆM"),
                noBorders,
                cell.formatted(9350, experience)
        );

        String styles = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:styles %s>
                <w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:asciiTheme="minorHAnsi" w:hAnsiTheme="minorHAnsi"/>
                <w:sz w:val="24"/></w:rPr></w:rPrDefault>
                <w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="278" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
                <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/>
                <w:pPr><w:spacing w:line="259" w:lineRule="auto"/></w:pPr><w:rPr><w:sz w:val="22"/></w:rPr></w:style>
                <w:style w:type="character" w:default="1" w:styleId="DefaultParagraphFont"><w:name w:val="Default Paragraph Font"/></w:style>
                <w:style w:type="table" w:default="1" w:styleId="TableNormal"><w:name w:val="Normal Table"/>
                <w:tblPr><w:tblInd w:w="0" w:type="dxa"/><w:tblCellMar><w:top w:w="0" w:type="dxa"/>
                <w:left w:w="108" w:type="dxa"/><w:bottom w:w="0" w:type="dxa"/><w:right w:w="108" w:type="dxa"/>
                </w:tblCellMar></w:tblPr></w:style>
                <w:style w:type="table" w:styleId="TableGrid"><w:name w:val="Table Grid"/><w:basedOn w:val="TableNormal"/>
                <w:pPr><w:spacing w:after="0" w:line="240" w:lineRule="auto"/></w:pPr><w:rPr><w:sz w:val="22"/></w:rPr>
                <w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4" w:space="0" w:color="auto"/>
                <w:bottom w:val="single" w:sz="4" w:space="0" w:color="auto"/></w:tblBorders></w:tblPr></w:style>
                <w:style w:type="paragraph" w:styleId="ListParagraph"><w:name w:val="List Paragraph"/><w:basedOn w:val="Normal"/>
                <w:pPr><w:ind w:left="720"/><w:contextualSpacing/></w:pPr></w:style>
                <w:style w:type="character" w:styleId="Hyperlink"><w:name w:val="Hyperlink"/>
                <w:rPr><w:color w:val="467886"/><w:u w:val="single"/></w:rPr></w:style>
                </w:styles>""".formatted(w);

        String numbering = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:numbering %s>
                <w:abstractNum w:abstractNumId="0"><w:multiLevelType w:val="hybridMultilevel"/>
                <w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="bullet"/><w:lvlText w:val=""/>
                <w:lvlJc w:val="left"/><w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr>
                <w:rPr><w:rFonts w:ascii="Symbol" w:hAnsi="Symbol" w:hint="default"/></w:rPr></w:lvl></w:abstractNum>
                <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num>
                </w:numbering>""".formatted(w);

        String settings = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:settings %s><w:defaultTabStop w:val="720"/><w:compat>
                <w:compatSetting w:name="compatibilityMode" w:uri="http://schemas.microsoft.com/office/word" w:val="15"/>
                <w:compatSetting w:name="overrideTableStyleFontSizeAndJustification" w:uri="http://schemas.microsoft.com/office/word" w:val="1"/>
                </w:compat></w:settings>""".formatted(w);

        String theme = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="Office Theme">
                <a:themeElements><a:clrScheme name="Office"/><a:fontScheme name="Office">
                <a:majorFont><a:latin typeface="Aptos Display"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont>
                <a:minorFont><a:latin typeface="Aptos"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont>
                </a:fontScheme><a:fmtScheme name="Office"/></a:themeElements></a:theme>""";

        String relationshipType = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
        String documentRelationships = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rIdStyles" Type="%1$sstyles" Target="styles.xml"/>
                <Relationship Id="rIdNumbering" Type="%1$snumbering" Target="numbering.xml"/>
                <Relationship Id="rIdSettings" Type="%1$ssettings" Target="settings.xml"/>
                <Relationship Id="rIdTheme" Type="%1$stheme" Target="theme/theme1.xml"/>
                <Relationship Id="rIdMail" Type="%1$shyperlink" Target="mailto:mau@example.com" TargetMode="External"/>
                </Relationships>""".formatted(relationshipType);
        String contentTypes = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
                <Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>
                <Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>
                <Override PartName="/word/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>
                </Types>""";
        String rootRelationships = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="%sofficeDocument" Target="word/document.xml"/>
                </Relationships>""".formatted(relationshipType);

        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", contentTypes);
        parts.put("_rels/.rels", rootRelationships);
        parts.put("word/_rels/document.xml.rels", documentRelationships);
        parts.put("word/document.xml", document);
        parts.put("word/styles.xml", styles);
        parts.put("word/numbering.xml", numbering);
        parts.put("word/settings.xml", settings);
        parts.put("word/theme/theme1.xml", theme);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, String> part : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(part.getKey()));
                zip.write(part.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }

        return bytes.toByteArray();
    }
}
