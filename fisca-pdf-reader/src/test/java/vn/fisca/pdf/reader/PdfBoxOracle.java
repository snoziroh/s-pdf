package vn.fisca.pdf.reader;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import vn.fisca.pdf.core.PdfRectangle;

import java.io.IOException;
import java.util.Calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** PDFBox as an independent reference: version, page count, boxes, rotation and metadata must agree with Fisca's reader. */
final class PdfBoxOracle {

    private PdfBoxOracle() {
    }

    static void assertAgrees(String name, byte[] pdf) throws IOException {
        try (PDDocument oracle = Loader.loadPDF(pdf); PdfReadDocument fisca = PdfReader.open(pdf)) {
            assertThat((double) oracle.getVersion()).as(name + " version")
                    .isCloseTo(fisca.version().major() + fisca.version().minor() / 10.0, within(0.001));
            assertThat(fisca.pageCount()).as(name + " page count").isEqualTo(oracle.getNumberOfPages());
            for (int i = 0; i < oracle.getNumberOfPages(); i++) {
                PDPage expected = oracle.getPage(i);
                PdfPageView actual = fisca.page(i);
                assertBox(name + " page " + i + " MediaBox", expected.getMediaBox(), actual.mediaBox());
                assertBox(name + " page " + i + " CropBox", expected.getCropBox(), clip(actual.cropBox(), actual.mediaBox()));
                assertThat(actual.rotation()).as(name + " page " + i + " rotation").isEqualTo(expected.getRotation());
                assertThat(actual.contentStreams().size()).as(name + " page " + i + " content streams")
                        .isEqualTo(expected.hasContents() ? countContents(expected) : 0);
            }
            PDDocumentInformation info = oracle.getDocumentInformation();
            PdfDocumentInfo actual = fisca.info();
            assertThat(actual.title()).as(name + " title").isEqualTo(info.getTitle());
            assertThat(actual.author()).as(name + " author").isEqualTo(info.getAuthor());
            assertThat(actual.subject()).as(name + " subject").isEqualTo(info.getSubject());
            assertThat(actual.keywords()).as(name + " keywords").isEqualTo(info.getKeywords());
            assertThat(actual.creator()).as(name + " creator").isEqualTo(info.getCreator());
            assertThat(actual.producer()).as(name + " producer").isEqualTo(info.getProducer());
            Calendar created = info.getCreationDate();
            if (created != null && actual.creationDate().isPresent()) {
                assertThat(actual.creationDate().get().toInstant().toEpochMilli()).as(name + " creation date")
                        .isEqualTo(created.getTimeInMillis());
            }
            if (created != null) {
                assertThat(actual.creationDateRaw()).as(name + " raw creation date").isNotNull();
            }
        }
    }

    private static int countContents(PDPage page) throws IOException {
        int count = 0;
        var iterator = page.getContentStreams();
        while (iterator.hasNext()) {
            iterator.next();
            count++;
        }
        return count;
    }

    private static PdfRectangle clip(PdfRectangle box, PdfRectangle to) {
        return new PdfRectangle(Math.max(box.llx(), to.llx()), Math.max(box.lly(), to.lly()),
                Math.min(box.urx(), to.urx()), Math.min(box.ury(), to.ury()));
    }

    private static void assertBox(String what, PDRectangle expected, PdfRectangle actual) {
        assertThat(new double[]{actual.llx(), actual.lly(), actual.urx(), actual.ury()}).as(what)
                .containsExactly(new double[]{expected.getLowerLeftX(), expected.getLowerLeftY(),
                        expected.getUpperRightX(), expected.getUpperRightY()}, within(0.001));
    }
}
