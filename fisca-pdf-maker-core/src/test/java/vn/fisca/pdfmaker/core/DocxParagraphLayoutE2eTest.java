package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

class DocxParagraphLayoutE2eTest {

    private static final Path FONTS = Path.of(
            "..",
            "fixtures",
            "corpus",
            "fonts"
    );

    @Test
    void appliesAlignmentAndParagraphSpacing()
            throws Exception {
        byte[] source = createDocument();

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(
                        NotoSansFontSet.fromDirectory(
                                FONTS
                        )
                );

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                source,
                                "paragraph-layout.bin"
                        )
                ).build()
        );

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            PositionStripper stripper =
                    new PositionStripper();

            String extracted =
                    stripper.getText(pdf)
                            .replaceAll("\\s+", " ")
                            .trim();

            assertThat(extracted).contains(
                    "LEFT MARKER",
                    "CENTER MARKER",
                    "RIGHT MARKER",
                    "LINE ONE",
                    "LINE TWO"
            );

            LinePosition left =
                    stripper.find("LEFT MARKER");

            LinePosition center =
                    stripper.find("CENTER MARKER");

            LinePosition right =
                    stripper.find("RIGHT MARKER");

            LinePosition lineOne =
                    stripper.find("LINE ONE");

            LinePosition lineTwo =
                    stripper.find("LINE TWO");

            assertThat(center.x())
                    .isGreaterThan(
                            left.x() + 100.0f
                    );

            assertThat(right.x())
                    .isGreaterThan(
                            center.x() + 100.0f
                    );

            /*
             * Double spacing doubles the natural line height. The document
             * names no font, so the Noto Sans metrics apply: 11 pt x 1.362.
             */
            assertThat(Math.abs(
                    lineTwo.y() - lineOne.y()
            )).isCloseTo(
                    2.0f * 11.0f * 1.362f,
                    offset(0.5f)
            );

            /*
             * Word separates paragraphs by the larger of the previous space
             * after and the next space before: 10 pt, then max(5, 5) pt.
             */
            float lineHeight = 11.0f * 1.362f;

            assertThat(
                    center.y() - left.y()
            ).isCloseTo(lineHeight + 10.0f, offset(0.5f));

            assertThat(
                    right.y() - center.y()
            ).isCloseTo(lineHeight + 5.0f, offset(0.5f));
        }
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {

            XWPFParagraph left =
                    document.createParagraph();

            left.setAlignment(
                    ParagraphAlignment.LEFT
            );

            left.createRun()
                    .setText("LEFT MARKER");

            XWPFParagraph center =
                    document.createParagraph();

            center.setAlignment(
                    ParagraphAlignment.CENTER
            );
            center.setSpacingBefore(200);
            center.setSpacingAfter(100);

            center.createRun()
                    .setText("CENTER MARKER");

            XWPFParagraph right =
                    document.createParagraph();

            right.setAlignment(
                    ParagraphAlignment.RIGHT
            );
            right.setSpacingBefore(100);

            right.createRun()
                    .setText("RIGHT MARKER");

            XWPFParagraph multiline =
                    document.createParagraph();

            multiline.setSpacingBetween(2.0);

            var run = multiline.createRun();

            run.setText("LINE ONE");
            run.addBreak(
                    BreakType.TEXT_WRAPPING
            );
            run.setText("LINE TWO");

            document.write(output);
            return output.toByteArray();
        }
    }

    private record LinePosition(
            String text,
            float x,
            float y
    ) {
    }

    private static final class PositionStripper
            extends PDFTextStripper {

        private final List<LinePosition> lines =
                new ArrayList<>();

        private PositionStripper()
                throws IOException {
            setSortByPosition(true);
        }

        @Override
        protected void writeString(
                String text,
                List<TextPosition> positions
        ) throws IOException {
            /*
             * Preserve PDFTextStripper's normal extraction.
             * Without this call, getText() returns no text.
             */
            super.writeString(
                    text,
                    positions
            );

            if (positions.isEmpty()) {
                return;
            }

            String normalized =
                    text.replaceAll("\\s+", " ")
                            .trim();

            if (normalized.isEmpty()) {
                return;
            }

            TextPosition first =
                    positions.getFirst();

            lines.add(new LinePosition(
                    normalized,
                    first.getXDirAdj(),
                    first.getYDirAdj()
            ));
        }

        private LinePosition find(
                String expected
        ) {
            return lines.stream()
                    .filter(line ->
                            line.text()
                                    .contains(expected))
                    .findFirst()
                    .orElseThrow(() ->
                            new AssertionError(
                                    "Could not find text position for: "
                                            + expected
                                            + "; captured="
                                            + lines
                            ));
        }
    }
}