package vn.fisca.pdfmaker.importer.spi;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ImportRequestTest {

    @Test
    void shouldCreateRequestForConcreteFormat() {
        ImportRequest request = new ImportRequest(
                new byte[]{1, 2, 3},
                DocumentFormat.DOCX,
                "document.docx"
        );

        assertThat(request.format())
                .isEqualTo(DocumentFormat.DOCX);

        assertThat(request.sourceName())
                .isEqualTo("document.docx");

        assertThat(request.content())
                .containsExactly(1, 2, 3);
    }

    @Test
    void shouldDefensivelyCopyInputBytes() {
        byte[] source = {1, 2, 3};

        ImportRequest request = new ImportRequest(
                source,
                DocumentFormat.HTML,
                "index.html"
        );

        source[0] = 99;

        byte[] returned = request.content();
        returned[1] = 88;

        assertThat(request.content())
                .containsExactly(1, 2, 3);
    }

    @Test
    void shouldNormalizeSourceName() {
        ImportRequest request = new ImportRequest(
                new byte[]{1},
                DocumentFormat.XML,
                "  invoice.xml  "
        );

        assertThat(request.sourceName())
                .isEqualTo("invoice.xml");
    }

    @Test
    void shouldNormalizeBlankSourceNameToNull() {
        ImportRequest request = new ImportRequest(
                new byte[]{1},
                DocumentFormat.XML,
                "   "
        );

        assertThat(request.sourceName())
                .isNull();
    }

    @Test
    void shouldRejectEmptyContent() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ImportRequest(
                        new byte[0],
                        DocumentFormat.XML,
                        null
                ))
                .withMessageContaining(
                        "content must not be empty"
                );
    }

    @Test
    void shouldRejectNullContent() {
        assertThatNullPointerException()
                .isThrownBy(() -> new ImportRequest(
                        null,
                        DocumentFormat.XML,
                        null
                ))
                .withMessage(
                        "content must not be null"
                );
    }

    @Test
    void shouldRejectAutoFormat() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ImportRequest(
                        new byte[]{1},
                        DocumentFormat.AUTO,
                        null
                ))
                .withMessageContaining(
                        "AUTO is not allowed"
                );
    }

    @Test
    void shouldRejectUnknownFormat() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ImportRequest(
                        new byte[]{1},
                        DocumentFormat.UNKNOWN,
                        null
                ))
                .withMessageContaining(
                        "UNKNOWN is not allowed"
                );
    }
}