package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TextCoverageTest {

    @Test
    void findsNothingMissingInTheSameText() throws Exception {
        byte[] pdf = pdf("Giấy đăng ký chứng thư số", "Bên A: Công ty Đức Hòa");

        TextCoverage coverage = TextCoverage.compare(pdf, pdf);

        assertThat(coverage.missingCharacters()).isZero();
        assertThat(coverage.characterRatio()).isEqualTo(1);
        assertThat(coverage.missingWords()).isEmpty();
        assertThat(coverage.extraWords()).isEmpty();
    }

    @Test
    void countsReferenceTextTheRenderedPdfLacks() throws Exception {
        byte[] reference = pdf("Giấy đăng ký chứng thư số", "Bên A: Công ty Đức Hòa");
        byte[] rendered = pdf("Giấy đăng ký chứng thư", "Bên A: Công ty Đức Hòa Hòa");

        TextCoverage coverage = TextCoverage.compare(rendered, reference);

        assertThat(coverage.missingWords()).isEqualTo(Map.of("số", 1));
        assertThat(coverage.extraWords()).isEqualTo(Map.of("Hòa", 1));
        assertThat(coverage.missingCharacters()).as("'s' and 'ố'; the extra 'Hòa' supplies neither").isEqualTo(2);
    }

    @Test
    void ignoresWhereLinesBreak() throws Exception {
        byte[] reference = pdf("Giấy đăng ký chứng thư số");
        byte[] rendered = pdf("Giấy đăng ký", "chứng thư số");

        assertThat(TextCoverage.compare(rendered, reference).missingCharacters()).isZero();
    }

    @Test
    void treatsUnicodeSpacesAsSpaces() throws Exception {
        byte[] reference = pdf("CÔNG TY");
        byte[] rendered = pdf("\u2003CÔNG\u00a0TY\u2003");

        TextCoverage coverage = TextCoverage.compare(rendered, reference);

        assertThat(coverage.missingWords()).isEmpty();
        assertThat(coverage.extraWords()).isEmpty();
    }

    private static byte[] pdf(String... paragraphs) throws Exception {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            for (String text : paragraphs) {
                document.createParagraph().createRun().setText(text);
            }

            document.write(bytes);

            return FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).bundledFonts(true).build()
                    .render(RenderRequest.builder(InputDocument.of(bytes.toByteArray(), "t.docx")).build())
                    .output();
        }
    }
}
