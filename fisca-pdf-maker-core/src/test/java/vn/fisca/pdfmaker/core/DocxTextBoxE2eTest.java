package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import javax.imageio.ImageIO;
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
 * DrawingML text boxes, groups and picture-filled shapes: the signing
 * placeholders Word templates put in a floating box must land on the same
 * page and position as the rest of the text, not disappear.
 *
 * <p>A 612 x 792 pt page with 72 pt margins; Noto Sans is the only font the
 * core tests load, and its first-line baseline sits 1.07 font sizes below
 * the top of the line box.</p>
 */
class DocxTextBoxE2eTest {

    private static final String W =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static final String NAMESPACES = " xmlns:w=\"" + W + "\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/"
            + "2006/relationships\""
            + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/"
            + "wordprocessingDrawing\""
            + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/"
            + "main\""
            + " xmlns:wps=\"http://schemas.microsoft.com/office/word/2010/"
            + "wordprocessingShape\""
            + " xmlns:wpg=\"http://schemas.microsoft.com/office/word/2010/"
            + "wordprocessingGroup\""
            + " xmlns:mc=\"http://schemas.openxmlformats.org/markup-"
            + "compatibility/2006\"";

    private static final String SECTION = """
            <w:sectPr>
            <w:pgSz w:w="12240" w:h="15840"/>
            <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"
                     w:header="720" w:footer="720" w:gutter="0"/>
            </w:sectPr>""";

    /** Word's default text box insets: 7.2 pt at the sides, 3.6 pt above and below. */
    private static final float SIDE_INSET = 7.2f;
    private static final float VERTICAL_INSET = 3.6f;

    /** Noto Sans: distance from the top of the first line box down to its baseline, per point of font size. */
    private static final float BASELINE_RATIO = 1.07f;

    @Test
    void drawsPlaceholderInsideAnAnchoredTextBox() throws Exception {
        String body = paragraph(textBox(
                "0", "0",
                pagePosition(914400, 1143000),
                2286000, 914400,
                "", "",
                "<w:p><w:r><w:rPr><w:sz w:val=\"24\"/></w:rPr>"
                        + "<w:t>{{ky_ten}}</w:t></w:r></w:p>"
        ));

        RenderResult result = render(body);

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("{{ky_ten}}");

            List<TextPosition> placeholder = line(glyphs(pdf, 1), "{{ky_ten}}");

            // The box starts 72 pt from the left and 90 pt from the top of the page.
            assertThat(placeholder.get(0).getXDirAdj())
                    .isCloseTo(72.0f + SIDE_INSET, within(0.1f));
            assertThat(placeholder.get(0).getYDirAdj())
                    .isCloseTo(90.0f + VERTICAL_INSET + 12.0f * BASELINE_RATIO, within(0.5f));
        }
    }

    @Test
    void drawsTheBoxOutlineAroundItsText() throws Exception {
        String shapeProperties = """
                <a:solidFill><a:srgbClr val="FFF2CC"/></a:solidFill>
                <a:ln w="12700"><a:solidFill><a:srgbClr val="C00000"/></a:solidFill></a:ln>""";
        String body = paragraph(textBox(
                "0", "0",
                pagePosition(914400, 1143000),
                2286000, 914400,
                shapeProperties, "",
                "<w:p><w:r><w:t>Ô chữ</w:t></w:r></w:p>"
        ));

        RenderResult result = render(body);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<float[]> boxes = rectangles(pdf.getPage(0));

            assertThat(boxes).hasSize(1);
            // Drawn around the centre of the box, which spans 180 x 72 pt.
            assertThat(boxes.get(0)[2]).isCloseTo(180.0f, within(0.01f));
            assertThat(boxes.get(0)[3]).isCloseTo(72.0f, within(0.01f));
            assertThat(boxes.get(0)[4]).isCloseTo(72.0f + 90.0f, within(0.01f));
            assertThat(boxes.get(0)[5]).isCloseTo(792.0f - 90.0f - 36.0f, within(0.01f));
        }
    }

    @Test
    void anchorsTextToTheTopMiddleOrBottomOfTheBox() throws Exception {
        String content = "<w:p><w:r><w:t>Chữ ký</w:t></w:r></w:p>";
        String body = paragraph(
                textBox("0", "0", pagePosition(914400, 1143000), 2286000, 1828800, "", "", content)
                        + textBox("1", "1", pagePosition(3657600, 1143000), 2286000, 1828800,
                        "", " anchor=\"ctr\"", content)
                        + textBox("2", "2", pagePosition(914400, 4572000), 2286000, 1828800,
                        "", " anchor=\"b\"", content)
        );

        RenderResult result = render(body);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf, 1);
            List<Float> baselines = new ArrayList<>();

            for (List<TextPosition> run : lines(glyphs)) {
                baselines.add(run.get(0).getYDirAdj());
            }

            assertThat(baselines).hasSize(3);
            float top = baselines.get(0);
            float centre = baselines.get(1);
            // The third box starts 270 pt lower down the page than the first two.
            float bottom = baselines.get(2) - 270.0f;

            // The top-anchored line starts right under the top inset.
            assertThat(top).isCloseTo(
                    90.0f + VERTICAL_INSET + DocxRunStyleResolver.DEFAULT_FONT_SIZE * BASELINE_RATIO,
                    within(0.5f));
            // Centring puts the line halfway between the two, and the descender of the
            // bottom-anchored line ends just above the bottom inset of the 144 pt box.
            assertThat(bottom - centre).isCloseTo(centre - top, within(0.05f));
            assertThat(90.0f + 144.0f - VERTICAL_INSET - bottom).isBetween(0.5f, 6.0f);
        }
    }

    @Test
    void placesEveryMemberOfAGroupInItsOwnBox() throws Exception {
        // The group's child space is twice its size on both axes, so members are drawn at half scale.
        String group = """
                <w:r><w:drawing>
                <wp:anchor behindDoc="0" relativeHeight="3" allowOverlap="1">
                %s
                <wp:extent cx="3810000" cy="1905000"/>
                <wp:wrapNone/>
                <wp:docPr id="9" name="Nhom"/>
                <a:graphic><a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingGroup">
                <wpg:wgp>
                <wpg:grpSpPr><a:xfrm>
                <a:off x="0" y="0"/><a:ext cx="3810000" cy="1905000"/>
                <a:chOff x="0" y="0"/><a:chExt cx="7620000" cy="3810000"/>
                </a:xfrm></wpg:grpSpPr>
                %s
                %s
                </wpg:wgp>
                </a:graphicData></a:graphic>
                </wp:anchor>
                </w:drawing></w:r>""".formatted(
                pagePosition(1270000, 2540000),
                groupShape(0, 0, 3810000, 3810000, "Trái"),
                groupShape(3810000, 0, 3810000, 3810000, "Phải")
        );

        RenderResult result = render("<w:p>" + group + "</w:p>");

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            TextPosition left = word(glyphs(pdf, 1), "Trái");
            TextPosition right = word(glyphs(pdf, 1), "Phải");

            // The group starts 100 pt from the left; its second member sits 150 pt further right.
            assertThat(left.getXDirAdj()).isCloseTo(100.0f + SIDE_INSET, within(0.1f));
            assertThat(right.getXDirAdj()).isCloseTo(250.0f + SIDE_INSET, within(0.1f));
            assertThat(right.getYDirAdj()).isCloseTo(left.getYDirAdj(), within(0.01f));
        }
    }

    @Test
    void drawsATextBoxAnchoredInsideATableCell() throws Exception {
        String box = textBox(
                "4", "4",
                """
                        <wp:positionH relativeFrom="column"><wp:posOffset>0</wp:posOffset></wp:positionH>
                        <wp:positionV relativeFrom="paragraph"><wp:posOffset>0</wp:posOffset></wp:positionV>""",
                1828800, 914400,
                "", "",
                "<w:p><w:r><w:t>Trong ô</w:t></w:r></w:p>"
        );
        String body = """
                <w:tbl>
                <w:tblPr><w:tblCellMar>
                <w:left w:w="0" w:type="dxa"/><w:right w:w="0" w:type="dxa"/>
                <w:top w:w="0" w:type="dxa"/><w:bottom w:w="0" w:type="dxa"/>
                </w:tblCellMar></w:tblPr>
                <w:tblGrid><w:gridCol w:w="6000"/></w:tblGrid>
                <w:tr><w:tc><w:p>%s<w:r><w:t>Ô bảng</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:p/>""".formatted(box);

        RenderResult result = render(body);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> inside = line(glyphs(pdf, 1), "Trong ô");

            assertThat(inside.get(0).getXDirAdj()).isCloseTo(72.0f + SIDE_INSET, within(0.1f));
        }
    }

    @Test
    void warnsAboutWrappingButNotAboutAnUnsupportedDrawing() throws Exception {
        String body = paragraph(textBox(
                "5", "5",
                pagePosition(914400, 1143000),
                2286000, 914400,
                "", "",
                "<w:p><w:r><w:t>Có bọc chữ</w:t></w:r></w:p>"
        ).replace("<wp:wrapNone/>", "<wp:wrapSquare wrapText=\"bothSides\"/>"));

        RenderResult result = render(body);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(DocxUnsupportedFeatureDetector.FLOATING_IMAGE_WARNING_CODE);
    }

    @Test
    void reportsContentInsideATextBoxThatIsStillNotRendered() throws Exception {
        String equation = "<m:oMath xmlns:m=\"http://schemas.openxmlformats.org/"
                + "officeDocument/2006/math\"><m:r><m:t>x</m:t></m:r></m:oMath>";
        String body = paragraph(textBox(
                "6", "6",
                pagePosition(914400, 1143000),
                2286000, 914400,
                "", "",
                "<w:p><w:r><w:t>Công thức</w:t></w:r>" + equation + "</w:p>"
        ));

        RenderResult result = render(body);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .contains(DocxUnsupportedFeatureDetector.EQUATION_WARNING_CODE);
    }

    @Test
    void takesTheDrawingMlBranchOfAlternateContentOverItsVmlFallback() throws Exception {
        String alternate = """
                <w:r><mc:AlternateContent>
                <mc:Choice Requires="wps">
                <w:drawing>
                <wp:anchor behindDoc="0" relativeHeight="7" allowOverlap="1">
                %s
                <wp:extent cx="2286000" cy="914400"/>
                <wp:wrapNone/>
                <wp:docPr id="7" name="Chon"/>
                <a:graphic><a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingShape">
                <wps:wsp>
                <wps:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></wps:spPr>
                <wps:txbx><w:txbxContent><w:p><w:r><w:t>Bản mới</w:t></w:r></w:p></w:txbxContent></wps:txbx>
                <wps:bodyPr/>
                </wps:wsp>
                </a:graphicData></a:graphic>
                </wp:anchor>
                </w:drawing>
                </mc:Choice>
                <mc:Fallback>
                <w:pict><v:rect xmlns:v="urn:schemas-microsoft-com:vml"
                                style="position:absolute;width:180pt;height:72pt">
                <v:textbox><w:txbxContent><w:p><w:r><w:t>Bản cũ</w:t></w:r></w:p></w:txbxContent></v:textbox>
                </v:rect></w:pict>
                </mc:Fallback>
                </mc:AlternateContent></w:r>""".formatted(pagePosition(914400, 1143000));

        RenderResult result = render("<w:p>" + alternate + "</w:p>");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            String text = new PDFTextStripper().getText(pdf);

            assertThat(text).contains("Bản mới");
            assertThat(text).doesNotContain("Bản cũ");
        }
    }

    @Test
    void drawsAShapeWhoseFillIsAPictureAsThatPicture() throws Exception {
        String body = paragraph("""
                <w:r><w:drawing>
                <wp:inline>
                <wp:extent cx="1524000" cy="762000"/>
                <wp:docPr id="10" name="Anh"/>
                <a:graphic><a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingShape">
                <wps:wsp>
                <wps:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
                <a:blipFill><a:blip r:embed="rIdImage"/><a:stretch><a:fillRect/></a:stretch></a:blipFill>
                </wps:spPr>
                <wps:bodyPr/>
                </wps:wsp>
                </a:graphicData></a:graphic>
                </wp:inline>
                </w:drawing></w:r>""");

        RenderResult result = render(body);

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<float[]> images = imagePlacements(pdf.getPage(0));

            assertThat(images).hasSize(1);
            assertThat(images.get(0)[0]).isCloseTo(120.0f, within(0.01f));
            assertThat(images.get(0)[1]).isCloseTo(60.0f, within(0.01f));
        }
    }

    @Test
    void drawsAPictureGroupedBesideATextBox() throws Exception {
        String group = """
                <w:r><w:drawing>
                <wp:anchor behindDoc="0" relativeHeight="8" allowOverlap="1">
                %s
                <wp:extent cx="3810000" cy="1905000"/>
                <wp:wrapNone/>
                <wp:docPr id="11" name="Nhom anh"/>
                <a:graphic><a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingGroup">
                <wpg:wgp>
                <wpg:grpSpPr><a:xfrm>
                <a:off x="0" y="0"/><a:ext cx="3810000" cy="1905000"/>
                <a:chOff x="0" y="0"/><a:chExt cx="3810000" cy="1905000"/>
                </a:xfrm></wpg:grpSpPr>
                %s
                <pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
                <pic:nvPicPr><pic:cNvPr id="12" name="image1.png"/><pic:cNvPicPr/></pic:nvPicPr>
                <pic:blipFill><a:blip r:embed="rIdImage"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
                <pic:spPr><a:xfrm><a:off x="1905000" y="0"/><a:ext cx="1905000" cy="1905000"/></a:xfrm>
                <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>
                </pic:pic>
                </wpg:wgp>
                </a:graphicData></a:graphic>
                </wp:anchor>
                </w:drawing></w:r>""".formatted(
                pagePosition(1270000, 2540000),
                groupShape(0, 0, 1905000, 1905000, "Kèm ảnh")
        );

        RenderResult result = render("<w:p>" + group + "</w:p>");

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(word(glyphs(pdf, 1), "Kèm ảnh").getXDirAdj())
                    .isCloseTo(100.0f + SIDE_INSET, within(0.1f));

            List<float[]> images = imagePlacements(pdf.getPage(0));

            assertThat(images).hasSize(1);
            assertThat(images.get(0)[0]).isCloseTo(150.0f, within(0.01f));
            // 150 pt right of the group's left edge, 150 pt tall at its top.
            assertThat(images.get(0)[2]).isCloseTo(100.0f + 150.0f, within(0.01f));
            assertThat(images.get(0)[3]).isCloseTo(792.0f - 200.0f - 150.0f, within(0.01f));
        }
    }

    private static String pagePosition(int x, int y) {
        return """
                <wp:positionH relativeFrom="page"><wp:posOffset>%d</wp:posOffset></wp:positionH>
                <wp:positionV relativeFrom="page"><wp:posOffset>%d</wp:posOffset></wp:positionV>"""
                .formatted(x, y);
    }

    /** A member of a group: a text box placed in the group's child coordinate space. */
    private static String groupShape(int x, int y, int cx, int cy, String text) {
        return """
                <wps:wsp>
                <wps:spPr><a:xfrm><a:off x="%d" y="%d"/><a:ext cx="%d" cy="%d"/></a:xfrm>
                <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></wps:spPr>
                <wps:txbx><w:txbxContent><w:p><w:r><w:t>%s</w:t></w:r></w:p></w:txbxContent></wps:txbx>
                <wps:bodyPr/>
                </wps:wsp>""".formatted(x, y, cx, cy, text);
    }

    private static String textBox(
            String id,
            String zOrder,
            String position,
            int cx,
            int cy,
            String shapeProperties,
            String bodyProperties,
            String content
    ) {
        return """
                <w:r><w:drawing>
                <wp:anchor behindDoc="0" relativeHeight="%s" allowOverlap="1">
                %s
                <wp:extent cx="%d" cy="%d"/>
                <wp:wrapNone/>
                <wp:docPr id="%s" name="Khung %s"/>
                <a:graphic><a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingShape">
                <wps:wsp>
                <wps:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom>%s</wps:spPr>
                <wps:txbx><w:txbxContent>%s</w:txbxContent></wps:txbx>
                <wps:bodyPr%s/>
                </wps:wsp>
                </a:graphicData></a:graphic>
                </wp:anchor>
                </w:drawing></w:r>""".formatted(
                zOrder, position, cx, cy, id, id, shapeProperties, content, bodyProperties);
    }

    private static String paragraph(String runs) {
        return "<w:p>" + runs + "</w:p>";
    }

    private static RenderResult render(String body) throws Exception {
        return FiscaPdfMaker.createRenderer().render(RenderRequest.builder(
                InputDocument.of(docx(body))
        ).build());
    }

    /**
     * The rectangles of a page as {@code a, d, width, height, e, f}: the
     * scale and translation of the transform in force, then the operands of
     * the {@code re} operator.
     */
    private static List<float[]> rectangles(PDPage page) throws IOException {
        List<Object> tokens = new PDFStreamParser(page).parse();
        List<float[]> rectangles = new ArrayList<>();
        float[] matrix = {1.0f, 1.0f, 0.0f, 0.0f};

        for (int index = 0; index < tokens.size(); index++) {
            if (!(tokens.get(index) instanceof Operator operator)) {
                continue;
            }

            if (operator.getName().equals("cm")) {
                matrix = new float[]{
                        number(tokens, index - 6), number(tokens, index - 3),
                        number(tokens, index - 2), number(tokens, index - 1)
                };
            } else if (operator.getName().equals("re")) {
                rectangles.add(new float[]{
                        matrix[0], matrix[1],
                        number(tokens, index - 2), number(tokens, index - 1),
                        matrix[2], matrix[3]
                });
            }
        }

        return rectangles;
    }

    /** Each image drawn on a page as {@code width, height, x, y}. */
    private static List<float[]> imagePlacements(PDPage page) throws IOException {
        List<Object> tokens = new PDFStreamParser(page).parse();
        List<float[]> placements = new ArrayList<>();
        float[] matrix = null;

        for (int index = 0; index < tokens.size(); index++) {
            if (!(tokens.get(index) instanceof Operator operator)) {
                continue;
            }

            if (operator.getName().equals("cm")) {
                matrix = new float[]{
                        number(tokens, index - 6), number(tokens, index - 3),
                        number(tokens, index - 2), number(tokens, index - 1)
                };
            } else if (operator.getName().equals("Do") && matrix != null) {
                placements.add(matrix);
            }
        }

        return placements;
    }

    private static float number(List<Object> tokens, int index) {
        return ((COSNumber) tokens.get(index)).floatValue();
    }

    private static List<TextPosition> glyphs(PDDocument pdf, int page)
            throws IOException {
        List<TextPosition> glyphs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void processTextPosition(TextPosition text) {
                glyphs.add(text);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(pdf);
        return glyphs;
    }

    /** Glyphs grouped by baseline, in the order the lines were drawn. */
    private static List<List<TextPosition>> lines(List<TextPosition> glyphs) {
        Map<Float, List<TextPosition>> lines = new LinkedHashMap<>();

        for (TextPosition glyph : glyphs) {
            lines.computeIfAbsent(glyph.getYDirAdj(), key -> new ArrayList<>())
                    .add(glyph);
        }

        return new ArrayList<>(lines.values());
    }

    /** The first glyph of a word, wherever it sits among the glyphs of a page. */
    private static TextPosition word(List<TextPosition> glyphs, String text) {
        StringBuilder drawn = new StringBuilder();
        List<Integer> starts = new ArrayList<>();

        for (TextPosition glyph : glyphs) {
            starts.add(drawn.length());
            drawn.append(glyph.getUnicode());
        }

        int at = drawn.indexOf(text);

        if (at < 0) {
            throw new AssertionError("No glyphs spelling " + text + " among [" + drawn + "]");
        }

        return glyphs.get(starts.indexOf(at));
    }

    private static List<TextPosition> line(List<TextPosition> glyphs, String prefix) {
        for (List<TextPosition> candidate : lines(glyphs)) {
            StringBuilder text = new StringBuilder();
            candidate.forEach(glyph -> text.append(glyph.getUnicode()));

            if (text.toString().strip().startsWith(prefix)) {
                return candidate;
            }
        }

        throw new AssertionError("No line starting with " + prefix);
    }

    private static byte[] docx(String body) throws IOException {
        String contentTypes = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Default Extension="png" ContentType="image/png"/>
                <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>""";
        String rootRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""";
        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document%s><w:body>
                %s
                %s
                </w:body></w:document>""".formatted(NAMESPACES, body, SECTION);

        String documentRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rIdImage" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                </Relationships>""";

        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", utf8(contentTypes));
        parts.put("_rels/.rels", utf8(rootRels));
        parts.put("word/_rels/document.xml.rels", utf8(documentRels));
        parts.put("word/document.xml", utf8(document));
        parts.put("word/media/image1.png", png());

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> part : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(part.getKey()));
                zip.write(part.getValue());
                zip.closeEntry();
            }
        }

        return bytes.toByteArray();
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);

        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                image.setRGB(x, y, 0x1976D2);
            }
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
