package vn.fisca.pdf.extract;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.awt.Color;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PdfTextExtractionTest {

    @Test
    void standardFontTextWithWinAnsiAccents() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            TestPdfs.text(content, TestPdfs.helvetica(), 14, 72, 700, "Hello PDF world");
            TestPdfs.text(content, new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD), 12, 72, 680,
                    "Café résumé – naïve “quoted”");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertThat(PdfTextExtractor.text(document)).isEqualTo("Hello PDF world\nCafé résumé – naïve “quoted”");
            List<TextLine> lines = TextLayout.lines(new PdfContentExtractor(document).page(0));
            assertThat(lines.get(1).spans().get(0).font().bold()).isTrue();
            assertThat(lines.get(1).spans().get(0).font().family()).isEqualTo("Times New Roman");
            assertThat(lines.get(0).spans().get(0).font().family()).isEqualTo("Arial");
            assertThat(lines.get(0).fontSize()).isCloseTo(14, within(0.01));
        }
    }

    @Test
    void vietnameseInEmbeddedType0FontsWithStylesAndColours() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            TestPdfs.text(content, TestPdfs.noto(doc, "Regular"), 12, 72, 700, TestPdfs.VIETNAMESE);
            TestPdfs.text(content, TestPdfs.noto(doc, "Bold"), 16, new Color(0xC0, 0x10, 0x20), 72, 670,
                    "Tiêu đề đậm màu đỏ");
            TestPdfs.text(content, TestPdfs.noto(doc, "Italic"), 10, 72, 650, "Chữ nghiêng ở đây");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            PageContent page = new PdfContentExtractor(document).page(0);
            assertThat(page.unmappedGlyphs()).isZero();
            List<TextLine> lines = TextLayout.lines(page);
            assertThat(lines).extracting(TextLine::text)
                    .containsExactly(TestPdfs.VIETNAMESE, "Tiêu đề đậm màu đỏ", "Chữ nghiêng ở đây");
            TextSpan bold = lines.get(1).spans().get(0);
            assertThat(bold.font().bold()).isTrue();
            assertThat(bold.font().family()).isEqualTo("Noto Sans");
            assertThat(bold.rgb()).isEqualTo(0xC01020);
            assertThat(bold.fontSize()).isCloseTo(16, within(0.01));
            assertThat(lines.get(2).spans().get(0).font().italic()).isTrue();
            assertThat(lines.get(0).baseline()).isCloseTo(841.89 - 700, within(0.01));
            assertThat(lines.get(0).x()).isCloseTo(72, within(0.01));
        }
    }

    @Test
    void glyphPositionsMatchPdfbox() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            content.setCharacterSpacing(0.7f);
            content.setWordSpacing(2.5f);
            content.setHorizontalScaling(90);
            TestPdfs.text(content, TestPdfs.helvetica(), 11, 50, 500, "Spacing and scaling test");
            TestPdfs.text(content, TestPdfs.noto(doc, "Regular"), 9, 60, 480, "Đường dẫn tới tệp");
        });
        List<TextPosition> expected = new ArrayList<>();
        try (PDDocument box = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    expected.add(text);
                }
            };
            stripper.writeText(box, new StringWriter());
        }
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            List<TextGlyph> glyphs = new PdfContentExtractor(document).page(0).glyphs();
            assertThat(glyphs).hasSameSizeAs(expected);
            for (int i = 0; i < glyphs.size(); i++) {
                TextGlyph ours = glyphs.get(i);
                TextPosition theirs = expected.get(i);
                assertThat(ours.text()).isEqualTo(theirs.getUnicode());
                assertThat(ours.x()).as("x of " + i).isCloseTo(theirs.getXDirAdj(), within(0.05));
                assertThat(ours.y()).as("y of " + i).isCloseTo(theirs.getYDirAdj(), within(0.05));
                assertThat(ours.width()).as("width of " + i).isCloseTo(theirs.getWidthDirAdj(), within(0.05));
            }
        }
    }

    @Test
    void type0FontWithoutToUnicodeFallsBackToTheEmbeddedCmap() throws Exception {
        byte[] pdf;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            // Not subset: PDFBox subsets drop the 'cmap' table, which this fallback reads.
            PDType0Font font = PDType0Font.load(doc,
                    new java.io.FileInputStream(TestPdfs.FONTS.resolve("NotoSans-Regular.ttf").toFile()), false);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                TestPdfs.text(content, font, 12, 72, 700, "Hà Nội 2026");
            }
            byte[] withToUnicode = TestPdfs.save(doc);
            try (PDDocument reloaded = Loader.loadPDF(withToUnicode)) {
                var fonts = reloaded.getPage(0).getResources().getCOSObject()
                        .getCOSDictionary(COSName.FONT);
                for (COSName key : fonts.keySet()) {
                    fonts.getCOSDictionary(key).removeItem(COSName.TO_UNICODE);
                }
                pdf = TestPdfs.save(reloaded);
            }
        }
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertThat(PdfTextExtractor.text(document)).isEqualTo("Hà Nội 2026");
        }
    }

    @Test
    void rotatedPagesReadInDisplayOrder() throws Exception {
        for (int rotation : new int[]{90, 180, 270}) {
            byte[] pdf = TestPdfs.onePage(PDRectangle.A4, rotation, (doc, page, content) -> {
                // Text drawn so it reads upright once the page is rotated.
                content.beginText();
                content.setFont(TestPdfs.helvetica(), 12);
                switch (rotation) {
                    case 90 -> content.setTextMatrix(new org.apache.pdfbox.util.Matrix(0, 1, -1, 0, 100, 100));
                    case 180 -> content.setTextMatrix(new org.apache.pdfbox.util.Matrix(-1, 0, 0, -1, 500, 700));
                    default -> content.setTextMatrix(new org.apache.pdfbox.util.Matrix(0, -1, 1, 0, 500, 700));
                }
                content.showText("Rotated page text");
                content.newLineAtOffset(0, -20);
                content.showText("Second line");
                content.endText();
            });
            try (PdfReadDocument document = PdfReader.open(pdf)) {
                PageContent page = new PdfContentExtractor(document).page(0);
                assertThat(page.glyphs()).allMatch(TextGlyph::horizontal);
                assertThat(TextLayout.text(page)).as("rotation " + rotation)
                        .isEqualTo("Rotated page text\nSecond line");
                assertThat(page.width()).isCloseTo(rotation == 180 ? 595.28 : 841.89, within(0.01));
            }
        }
    }

    @Test
    void twoColumnsAreReadColumnByColumnAfterAFullWidthTitle() throws Exception {
        String[] left = {"Left column line one", "left column line two", "left column line three",
                "left column line four"};
        String[] right = {"Right column line one", "right column line two", "right column line three",
                "right column line four"};
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            TestPdfs.text(content, TestPdfs.helvetica(), 18, 72, 780, "A title that spans both columns of the page");
            for (int i = 0; i < 4; i++) {
                TestPdfs.text(content, TestPdfs.helvetica(), 11, 72, 740 - i * 14, left[i]);
                TestPdfs.text(content, TestPdfs.helvetica(), 11, 320, 740 - i * 14, right[i]);
            }
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            List<String> lines = TextLayout.lines(new PdfContentExtractor(document).page(0)).stream()
                    .map(TextLine::text).toList();
            List<String> expected = new ArrayList<>();
            expected.add("A title that spans both columns of the page");
            expected.addAll(List.of(left));
            expected.addAll(List.of(right));
            assertThat(lines).containsExactlyElementsOf(expected);
        }
    }

    @Test
    void shortTableCellsStayInRows() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            String[][] rows = {{"Name", "Qty", "Price"}, {"Pen", "2", "10"}, {"Book", "1", "50"},
                    {"Bag", "3", "90"}};
            for (int r = 0; r < rows.length; r++) {
                for (int c = 0; c < 3; c++) {
                    TestPdfs.text(content, TestPdfs.helvetica(), 11, 72 + c * 150, 700 - r * 16, rows[r][c]);
                }
            }
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertThat(PdfTextExtractor.text(document))
                    .isEqualTo("Name  Qty  Price\nPen  2  10\nBook  1  50\nBag  3  90");
        }
    }

    @Test
    void formXObjectsAreFollowedAndFakeBoldDuplicatesDropped() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            PDFormXObject form = TestPdfs.form(doc, "Inside a form");
            content.saveGraphicsState();
            content.transform(org.apache.pdfbox.util.Matrix.getTranslateInstance(100, 600));
            content.drawForm(form);
            content.restoreGraphicsState();
            TestPdfs.text(content, TestPdfs.helvetica(), 12, 100, 500, "Bold by overprint");
            TestPdfs.text(content, TestPdfs.helvetica(), 12, 100.3f, 500, "Bold by overprint");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            PageContent page = new PdfContentExtractor(document).page(0);
            assertThat(TextLayout.text(page)).isEqualTo("Inside a form\n\nBold by overprint");
            TextGlyph inForm = page.glyphs().get(0);
            assertThat(inForm.x()).isCloseTo(100, within(0.01));
            assertThat(inForm.y()).isCloseTo(841.89 - 610, within(0.01));
        }
    }

    @Test
    void combiningMarksJoinTheirBaseLetter() {
        FontInfo font = FontInfo.UNKNOWN;
        List<TextGlyph> glyphs = List.of(
                new TextGlyph("e", 10, 100, 6, 12, 0, font, 0, false, 0),
                new TextGlyph("̂", 10, 100, 0, 12, 0, font, 0, false, 1),
                new TextGlyph("́", 10, 100, 0, 12, 0, font, 0, false, 2),
                new TextGlyph("n", 16, 100, 6, 12, 0, font, 0, false, 3));
        PageContent page = new PageContent(0, 600, 800, Matrix.IDENTITY, glyphs, List.of(), 0, 0);
        assertThat(TextLayout.text(page)).isEqualTo("ến");
    }

    @Test
    void textLayerOfScannedPagesIsKeptAndMarkedInvisible() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            content.setRenderingMode(org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
            TestPdfs.text(content, TestPdfs.helvetica(), 12, 72, 700, "OCR layer");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            PageContent page = new PdfContentExtractor(document).page(0);
            assertThat(page.glyphs()).allMatch(TextGlyph::invisible);
            assertThat(TextLayout.text(page)).isEqualTo("OCR layer");
        }
    }

    @Test
    void damagedContentIsSkippedNotFatal() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            content.appendRawCommands("BT /Missing 12 Tf 72 700 Td (Still read) Tj ET\n");
            content.appendRawCommands("q 1 0 0 1 0 0 cm /NoSuchImage Do Q ] >> {\n");
            content.appendRawCommands("BT /F9 12 Tf 72 680 Td (After junk) Tj ET\n");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            PageContent page = new PdfContentExtractor(document).page(0);
            assertThat(page.recoveredErrors()).isPositive();
            assertThat(TextLayout.text(page)).isEqualTo("Still read\nAfter junk");
        }
    }

    @Test
    void officeDocumentsMatchThePdfboxOracle() throws Exception {
        String[][] inputs = {
                {"docx/DOCX-BASE-001/input.docx", "a.docx"},
                {"docx/DOCX-TPL-001/input.docx", "b.docx"},
                {"docx/DOCX-JUSTIFY-001/input.docx", "c.docx"},
                {"xlsx/XLSX-BASE-001/input.xlsx", "d.xlsx"},
                {"pptx/PPTX-BASE-001/input.pptx", "e.pptx"}};
        for (String[] input : inputs) {
            byte[] pdf = TestPdfs.office(input[0], input[1]);
            assertSameLetters(input[0], pdf);
        }
    }

    @Test
    void referencePdfsFromOtherProducersMatchThePdfboxOracle() throws Exception {
        for (String path : new String[]{"docx/DOCX-BASE-001", "docx/DOCX-TPL-001", "docx/DOCX-TPL-002",
                "docx/DOCX-TPL-003", "docx/DOCX-TPL-004", "docx/DOCX-TPL-005", "docx/DOCX-JUSTIFY-001",
                "pptx/PPTX-BASE-001"}) {
            java.nio.file.Path reference = TestPdfs.CORPUS.resolve(path).resolve("reference.pdf");
            if (java.nio.file.Files.exists(reference)) {
                assertSameLetters(path, java.nio.file.Files.readAllBytes(reference));
            }
        }
    }

    private static void assertSameLetters(String name, byte[] pdf) throws IOException {
        String expected = TestPdfs.letters(TestPdfs.pdfboxText(pdf));
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            String actual = TestPdfs.letters(PdfTextExtractor.text(document));
            assertThat(sorted(actual)).as(name + " letters").isEqualTo(sorted(expected));
        }
    }

    private static String sorted(String text) {
        return text.codePoints().sorted().collect(StringBuilder::new, StringBuilder::appendCodePoint,
                StringBuilder::append).toString();
    }
}
