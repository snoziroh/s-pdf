package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DocxStyleInheritanceE2eTest {

    private static final Path CORPUS = Path.of(
            "..",
            "fixtures",
            "corpus"
    );

    @Test
    void resolvesHeadingFormattingFromParagraphStyle()
            throws Exception {
        byte[] source = Files.readAllBytes(
                CORPUS.resolve(
                        "docx/DOCX-BASE-001/input.docx"
                )
        );

        NotoSansFontSet fontSet =
                NotoSansFontSet.fromDirectory(
                        CORPUS.resolve("fonts")
                );

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(fontSet);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                source,
                                "style-inheritance.bin"
                        )
                ).build()
        );

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(3);

            String text = new PDFTextStripper()
                    .getText(pdf)
                    .replaceAll("\\s+", " ");

            assertThat(text).contains(
                    "Báo cáo thử nghiệm bố cục",
                    "Phần ngang",
                    "Đoạn văn cơ sở dùng để kiểm tra "
                            + "thứ tự văn bản"
            );

            Set<String> pageOneFonts =
                    collectFontNames(
                            pdf.getPage(0)
                                    .getResources()
                    );

            assertThat(pageOneFonts)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-Bold"
                            )
                                    && !name.contains(
                                    "BoldItalic"
                            ));

            assertThat(pageOneFonts)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-Italic"
                            ));

            assertThat(pageOneFonts)
                    .anyMatch(name ->
                            name.contains(
                                    "NotoSans-BoldItalic"
                            ));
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