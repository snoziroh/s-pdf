package vn.fisca.pdf.manipulation;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class PdfMetadataEditingTest {

    private static byte[] source() {
        return Pdfs.onePage("")
                .obj(9, "<< /Title (Old) /Author (Ann) /Subject (S) /Producer (OldProd) /Company (Fisca) "
                        + "/DocumentId (X-1) /ModDate (D:20200101000000Z) /CreationDate (D:20190101000000Z) >>")
                .classic("/Root 1 0 R /Info 9 0 R");
    }

    private static PDDocumentInformation info(byte[] pdf, java.util.function.Consumer<PDDocumentInformation> check)
            throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            check.accept(info);
            return info;
        }
    }

    @Test
    void addingAWatermarkLeavesEveryInfoEntryAlone() throws Exception {
        try (PdfReadDocument document = PdfReader.open(source())) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfWatermarks.addText(output, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(PdfTextStyle.of(
                    PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 30), 0.5));
            byte[] out = PdfEditingStructureTest.write(output);
            info(out, info -> {
                assertThat(info.getTitle()).isEqualTo("Old");
                assertThat(info.getAuthor()).isEqualTo("Ann");
                assertThat(info.getSubject()).isEqualTo("S");
                assertThat(info.getProducer()).as("an edit does not claim the file").isEqualTo("OldProd");
                assertThat(info.getCustomMetadataValue("Company")).isEqualTo("Fisca");
                assertThat(info.getCustomMetadataValue("DocumentId")).isEqualTo("X-1");
                assertThat(info.getModificationDate().toInstant()).isEqualTo(
                        OffsetDateTime.of(2020, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
            });
        }
    }

    @Test
    void entriesCanBeChangedAddedAndRemovedWithUnicodeAndTheOracleAgrees() throws Exception {
        try (PdfReadDocument document = PdfReader.open(source())) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            OffsetDateTime created = OffsetDateTime.of(2026, 10, 7, 8, 30, 15, 0, ZoneOffset.ofHours(7));
            output.metadata().title("Tiêu đề tài liệu").author("Nguyễn Văn A").keywords("hợp đồng, ký số")
                    .remove("Subject").custom("Phòng ban", "Kế toán").creationDate(created).producer("Fisca Edit");
            assertThat(output.metadata().get("Title")).isEqualTo("Tiêu đề tài liệu");
            byte[] out = PdfEditingStructureTest.write(output);
            info(out, info -> {
                assertThat(info.getTitle()).isEqualTo("Tiêu đề tài liệu");
                assertThat(info.getAuthor()).isEqualTo("Nguyễn Văn A");
                assertThat(info.getKeywords()).isEqualTo("hợp đồng, ký số");
                assertThat(info.getSubject()).isNull();
                assertThat(info.getProducer()).isEqualTo("Fisca Edit");
                assertThat(info.getCustomMetadataValue("Company")).as("untouched custom key survives").isEqualTo("Fisca");
                assertThat(info.getCustomMetadataValue("Phòng ban")).isEqualTo("Kế toán");
                assertThat(info.getCreationDate().toInstant()).isEqualTo(created.toInstant());
                assertThat(info.getModificationDate().toInstant()).as("ModDate untouched, never stamped with now")
                        .isEqualTo(OffsetDateTime.of(2020, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
            });
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.info().title()).isEqualTo("Tiêu đề tài liệu");
                assertThat(result.info().creationDateRaw()).isEqualTo("D:20261007083015+07'00'");
            }
        }
    }

    @Test
    void clearingStartsFromNothingAndNoModDateIsInvented() throws Exception {
        try (PdfReadDocument document = PdfReader.open(source())) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            output.metadata().clear().title("Only");
            byte[] out = PdfEditingStructureTest.write(output);
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.info().raw().entries()).hasSize(1);
                assertThat(result.info().title()).isEqualTo("Only");
                assertThat(result.info().modDateRaw()).isNull();
            }
        }
    }

    @Test
    void aSourceWithoutInfoGetsOnlyWhatIsSetAndOutputStaysDeterministic() throws Exception {
        byte[][] runs = new byte[2][];
        for (int i = 0; i < 2; i++) {
            try (PdfReadDocument document = PdfReader.open(Pdfs.pages(1, 1))) {
                PdfOutputDocument output = PdfManipulation.edit(document);
                output.metadata().title("Chỉ tiêu đề");
                runs[i] = PdfEditingStructureTest.write(output);
            }
        }
        assertThat(runs[1]).isEqualTo(runs[0]);
        try (PdfReadDocument result = PdfReader.open(runs[0])) {
            assertThat(result.info().raw().entries()).hasSize(1);
            assertThat(result.info().producer()).isNull();
        }
    }

    @Test
    void theMergePolicyOf6BIsUnchangedByEditing() {
        try (PdfReadDocument document = PdfReader.open(source())) {
            byte[] merged = Pdfs.run(o -> PdfManipulation.merge(java.util.List.of(document), o));
            try (PdfReadDocument result = PdfReader.open(merged)) {
                assertThat(result.info().producer()).isEqualTo("Fisca PDF Manipulation");
                assertThat(result.info().raw().get("Company")).as("merge keeps only the basic fields").isNull();
            }
        }
    }
}
