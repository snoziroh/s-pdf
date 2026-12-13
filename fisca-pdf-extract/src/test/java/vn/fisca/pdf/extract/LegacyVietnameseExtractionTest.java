package vn.fisca.pdf.extract;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PDFs printed from documents in pre-Unicode Vietnamese fonts carry the old font's bytes through WinAnsiEncoding, so
 * plain extraction reads "Céng hoµ". Spans must come out in Unicode with the Unicode family that looks the same.
 */
class LegacyVietnameseExtractionTest {

    @Test
    void tcvn3AndVniTextIsExtractedAsUnicode() throws Exception {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (doc, page, content) -> {
            PDType1Font tcvn3 = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            tcvn3.getCOSObject().setName(COSName.BASE_FONT, "VnTime");
            TestPdfs.text(content, tcvn3, 12, 72, 700, "Céng hoµ x· héi chñ nghÜa ViÖt Nam");
            PDType1Font vni = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            vni.getCOSObject().setName(COSName.BASE_FONT, "VNI-Helve-Bold");
            TestPdfs.text(content, vni, 12, 72, 680, "Ñoäc laäp - Töï do - Haïnh phuùc");
            PDType1Font plain = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            TestPdfs.text(content, plain, 12, 72, 660, "Café résumé");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            List<TextLine> lines = TextLayout.lines(new PdfContentExtractor(document).page(0));
            assertThat(lines).extracting(TextLine::text).containsExactly(
                    "Cộng hoà xã hội chủ nghĩa Việt Nam",
                    "Độc lập - Tự do - Hạnh phúc",
                    "Café résumé");
            assertThat(lines.get(0).spans().get(0).font().family()).isEqualTo("Times New Roman");
            assertThat(lines.get(1).spans().get(0).font().family()).isEqualTo("Arial");
            assertThat(lines.get(1).spans().get(0).font().bold()).isTrue();
            assertThat(PdfTextExtractor.text(document)).contains("Cộng hoà xã hội");
        }
    }
}
