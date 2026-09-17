package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DocxDirectRunFormattingE2eTest {

    private static final Path FONTS = Path.of(
            "..",
            "fixtures",
            "corpus",
            "fonts"
    );

    @Test
    void embedsAndUsesAllFourNotoSansFaces()
            throws Exception {
        byte[] source = createFormattedDocx();

        NotoSansFontSet fontSet =
                NotoSansFontSet.fromDirectory(FONTS);

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(fontSet);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                source,
                                "direct-formatting.bin"
                        )
                ).build()
        );

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(1);

            String text =
                    new PDFTextStripper()
                            .getText(pdf)
                            .replaceAll("\\s+", " ")
                            .trim();

            assertThat(text).contains(
                    "Thường",
                    "Đậm",
                    "Nghiêng",
                    "Đậm nghiêng",
                    "Màu lớn"
            );

            Set<String> fontNames =
                    collectFontNames(
                            pdf.getPage(0)
                                    .getResources()
                    );

            assertThat(fontNames)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-Regular"
                            ));

            assertThat(fontNames)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-Bold"
                            )
                                    && !name.contains(
                                    "BoldItalic"
                            ));

            assertThat(fontNames)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-Italic"
                            ));

            assertThat(fontNames)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-BoldItalic"
                            ));
        }
    }

    private byte[] createFormattedDocx()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {

            XWPFParagraph paragraph =
                    document.createParagraph();

            XWPFRun regular =
                    paragraph.createRun();
            regular.setText("Thường ");

            XWPFRun bold =
                    paragraph.createRun();
            bold.setBold(true);
            bold.setText("Đậm ");

            XWPFRun italic =
                    paragraph.createRun();
            italic.setItalic(true);
            italic.setText("Nghiêng ");

            XWPFRun boldItalic =
                    paragraph.createRun();
            boldItalic.setBold(true);
            boldItalic.setItalic(true);
            boldItalic.setText("Đậm nghiêng ");

            XWPFRun coloredLarge =
                    paragraph.createRun();
            coloredLarge.setColor("1F4E79");
            coloredLarge.setFontSize(18);
            coloredLarge.setText("Màu lớn");

            document.write(output);
            return output.toByteArray();
        }
    }

    private Set<String> collectFontNames(
            PDResources resources
    ) throws Exception {
        Set<String> result = new HashSet<>();

        for (var resourceName
                : resources.getFontNames()) {
            PDFont font =
                    resources.getFont(resourceName);

            if (font != null
                    && font.getName() != null) {
                result.add(font.getName());
            }
        }

        return result;
    }
}