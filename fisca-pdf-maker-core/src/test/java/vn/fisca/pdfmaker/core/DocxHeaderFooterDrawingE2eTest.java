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
 * Letterhead layout: a floating logo positioned against the margins, styled
 * right-aligned header text and an inline footer picture.
 */
class DocxHeaderFooterDrawingE2eTest {

    private static final String W =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static final String NAMESPACES = " xmlns:w=\"" + W + "\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/"
            + "2006/relationships\""
            + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/"
            + "wordprocessingDrawing\""
            + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/"
            + "main\""
            + " xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/"
            + "picture\"";

    /** 612 x 792 pt page; margins top 135, left 63, right 56.7; header 27. */
    private static final String SECTION = """
            <w:sectPr>
            <w:headerReference w:type="default" r:id="rIdHeader"/>
            <w:footerReference w:type="default" r:id="rIdFooter"/>
            <w:pgSz w:w="12240" w:h="15840"/>
            <w:pgMar w:top="2700" w:right="1134" w:bottom="1134" w:left="1260"
                     w:header="540" w:footer="720" w:gutter="0"/>
            </w:sectPr>""";

    private static final String LETTERHEAD = """
            <w:p>
            <w:pPr><w:jc w:val="right"/></w:pPr>
            <w:r>
            <w:drawing>
            <wp:anchor distT="0" distB="0" distL="0" distR="0" simplePos="0"
                       relativeHeight="1" behindDoc="0" locked="0"
                       layoutInCell="1" allowOverlap="1">
            <wp:simplePos x="0" y="0"/>
            <wp:positionH relativeFrom="margin"><wp:posOffset>-633730</wp:posOffset></wp:positionH>
            <wp:positionV relativeFrom="margin"><wp:posOffset>-1714500</wp:posOffset></wp:positionV>
            <wp:extent cx="1711325" cy="1709420"/>
            <wp:wrapSquare wrapText="bothSides"/>
            <wp:docPr id="1" name="Logo"/>
            %s
            </wp:anchor>
            </w:drawing>
            </w:r>
            <w:r><w:rPr><w:b/><w:sz w:val="32"/></w:rPr><w:t>TRƯỜNG ĐẠI </w:t></w:r>
            <w:r><w:rPr><w:b/><w:sz w:val="32"/></w:rPr><w:t>HỌC THĂNG LONG</w:t></w:r>
            </w:p>
            <w:p>
            <w:pPr><w:jc w:val="right"/></w:pPr>
            <w:r><w:t xml:space="preserve">Địa chỉ: Nghiêm Xuân Yêm – Hà Nội</w:t></w:r>
            </w:p>""";

    @Test
    void drawsFloatingLogoAtMarginRelativePosition() throws Exception {
        RenderResult result = render(LETTERHEAD, "");

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);

            for (PDPage page : pdf.getPages()) {
                List<float[]> images = imagePlacements(page);

                assertThat(images).hasSize(1);
                float[] logo = images.get(0);
                // width, height, x, y from the cm operator
                assertThat(logo[0]).isCloseTo(134.75f, within(0.1f));
                assertThat(logo[1]).isCloseTo(134.60f, within(0.1f));
                assertThat(logo[2]).isCloseTo(63.0f - 49.90f, within(0.1f));
                assertThat(logo[3]).isCloseTo(792.0f - 134.60f, within(0.1f));
            }
        }
    }

    @Test
    void keepsHeaderRunFormattingAndAlignment() throws Exception {
        RenderResult result = render(LETTERHEAD, "");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf, 1);
            List<TextPosition> title = line(glyphs, "TRƯỜNG ĐẠI HỌC THĂNG LONG");
            List<TextPosition> address = line(glyphs, "Địa chỉ");

            assertThat(title).allSatisfy(glyph -> {
                assertThat(glyph.getFontSizeInPt()).isCloseTo(16.0f, within(0.01f));
                assertThat(glyph.getFont().getName()).contains("Bold");
            });
            assertThat(address).allSatisfy(glyph -> {
                assertThat(glyph.getFontSizeInPt()).isCloseTo(11.0f, within(0.01f));
                assertThat(glyph.getFont().getName()).doesNotContain("Bold");
            });

            float rightEdge = 612.0f - 56.7f;
            assertThat(lastGlyphEnd(title)).isCloseTo(rightEdge, within(0.5f));

            // The 16 pt title sits below the header distance, above the address.
            float titleBaseline = title.get(0).getYDirAdj();
            float addressBaseline = address.get(0).getYDirAdj();
            assertThat(titleBaseline).isCloseTo(27.0f + 16.0f * 1.07f, within(0.5f));
            assertThat(addressBaseline - titleBaseline).isGreaterThan(16.0f);

            String body = new PDFTextStripper().getText(pdf);
            assertThat(body.indexOf("TRƯỜNG ĐẠI HỌC THĂNG LONG"))
                    .isLessThan(body.indexOf("Nội dung thư"));
        }
    }

    @Test
    void drawsInlineFooterPictureBesidePageNumber() throws Exception {
        String footer = """
                <w:p>
                <w:pPr><w:jc w:val="center"/></w:pPr>
                <w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0">
                <wp:extent cx="508000" cy="254000"/>
                <wp:docPr id="2" name="Mark"/>
                %s
                </wp:inline></w:drawing></w:r>
                <w:r><w:t xml:space="preserve"> Trang </w:t></w:r>
                <w:r><w:fldChar w:fldCharType="begin"/></w:r>
                <w:r><w:instrText xml:space="preserve"> PAGE </w:instrText></w:r>
                <w:r><w:fldChar w:fldCharType="separate"/></w:r>
                <w:r><w:t>1</w:t></w:r>
                <w:r><w:fldChar w:fldCharType="end"/></w:r>
                </w:p>""";

        RenderResult result = render("", footer);

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            for (int page = 1; page <= 2; page++) {
                List<float[]> images = imagePlacements(pdf.getPage(page - 1));

                assertThat(images).hasSize(1);
                assertThat(images.get(0)[0]).isCloseTo(40.0f, within(0.01f));
                assertThat(images.get(0)[1]).isCloseTo(20.0f, within(0.01f));
                // Picture bottom rests on the footer baseline above the footer distance.
                assertThat(images.get(0)[3]).isGreaterThan(36.0f);

                List<TextPosition> footerText =
                        line(glyphs(pdf, page), "Trang " + page);
                assertThat(footerText.get(0).getXDirAdj())
                        .isGreaterThanOrEqualTo(images.get(0)[2] + 40.0f - 0.01f);
            }
        }
    }

    @Test
    void drawsPictureInsideHeaderTable() throws Exception {
        String header = """
                <w:tbl>
                <w:tblGrid><w:gridCol w:w="4000"/></w:tblGrid>
                <w:tr><w:tc><w:p>
                <w:r><w:t>Ô có logo</w:t></w:r>
                <w:r><w:drawing><wp:inline>
                <wp:extent cx="508000" cy="254000"/><wp:docPr id="3" name="Cell"/>
                %s
                </wp:inline></w:drawing></w:r>
                </w:p></w:tc></w:tr>
                </w:tbl>""";

        RenderResult result = render(header, "");

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("Ô có logo");

            for (PDPage page : pdf.getPages()) {
                assertThat(imagePlacements(page)).hasSize(1);
            }
        }
    }

    private static RenderResult render(String headerBody, String footerBody)
            throws Exception {
        return FiscaPdfMaker.createRenderer().render(RenderRequest.builder(
                InputDocument.of(docx(headerBody, footerBody))
        ).build());
    }

    private static List<float[]> imagePlacements(PDPage page)
            throws IOException {
        PDFStreamParser parser = new PDFStreamParser(page);
        List<Object> tokens = parser.parse();
        List<float[]> placements = new ArrayList<>();
        float[] lastMatrix = null;

        for (int index = 0; index < tokens.size(); index++) {
            if (!(tokens.get(index) instanceof Operator operator)) {
                continue;
            }

            if (operator.getName().equals("cm")) {
                lastMatrix = new float[6];

                for (int operand = 0; operand < 6; operand++) {
                    lastMatrix[operand] = ((COSNumber) tokens.get(
                            index - 6 + operand
                    )).floatValue();
                }
            } else if (operator.getName().equals("Do") && lastMatrix != null) {
                placements.add(new float[]{
                        lastMatrix[0], lastMatrix[3],
                        lastMatrix[4], lastMatrix[5]
                });
            }
        }

        return placements;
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

    /** Glyphs of the first line (same baseline) whose text starts with prefix. */
    private static List<TextPosition> line(
            List<TextPosition> glyphs,
            String prefix
    ) {
        Map<Float, List<TextPosition>> lines = new LinkedHashMap<>();

        for (TextPosition glyph : glyphs) {
            lines.computeIfAbsent(glyph.getYDirAdj(), key -> new ArrayList<>())
                    .add(glyph);
        }

        for (List<TextPosition> candidate : lines.values()) {
            StringBuilder text = new StringBuilder();
            candidate.forEach(glyph -> text.append(glyph.getUnicode()));

            if (text.toString().strip().startsWith(prefix)) {
                return candidate;
            }
        }

        throw new AssertionError("No line starting with " + prefix
                + " among " + lines.size() + " lines");
    }

    private static float lastGlyphEnd(List<TextPosition> glyphs) {
        TextPosition last = glyphs.get(glyphs.size() - 1);
        return last.getXDirAdj() + last.getWidthDirAdj();
    }

    private static String picture() {
        return """
                <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                <pic:pic><pic:nvPicPr><pic:cNvPr id="0" name="image1.png"/><pic:cNvPicPr/></pic:nvPicPr>
                <pic:blipFill><a:blip r:embed="rIdImage"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
                <pic:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>
                </pic:pic></a:graphicData></a:graphic>""";
    }

    private static byte[] docx(String headerBody, String footerBody)
            throws IOException {
        String contentTypes = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Default Extension="png" ContentType="image/png"/>
                <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                <Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>
                <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
                </Types>""";
        String rootRels = relationships(
                "rId1",
                "officeDocument",
                "word/document.xml"
        );
        String documentRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rIdHeader" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
                <Relationship Id="rIdFooter" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
                </Relationships>""";
        String partRels = relationships("rIdImage", "image", "media/image1.png");
        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document%s><w:body>
                <w:p><w:r><w:t>Nội dung thư trang một</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/><w:t>Trang hai</w:t></w:r></w:p>
                %s
                </w:body></w:document>""".formatted(NAMESPACES, SECTION);
        String header = "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                + "standalone=\"yes\"?>\n<w:hdr" + NAMESPACES + ">"
                + headerBody.formatted(picture()) + "<w:p/></w:hdr>";
        String footer = "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                + "standalone=\"yes\"?>\n<w:ftr" + NAMESPACES + ">"
                + footerBody.formatted(picture()) + "<w:p/></w:ftr>";

        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", utf8(contentTypes));
        parts.put("_rels/.rels", utf8(rootRels));
        parts.put("word/_rels/document.xml.rels", utf8(documentRels));
        parts.put("word/document.xml", utf8(document));
        parts.put("word/header1.xml", utf8(header));
        parts.put("word/_rels/header1.xml.rels", utf8(partRels));
        parts.put("word/footer1.xml", utf8(footer));
        parts.put("word/_rels/footer1.xml.rels", utf8(partRels));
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

    private static String relationships(String id, String type, String target) {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="%s" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/%s" Target="%s"/>
                </Relationships>""".formatted(id, type, target);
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
