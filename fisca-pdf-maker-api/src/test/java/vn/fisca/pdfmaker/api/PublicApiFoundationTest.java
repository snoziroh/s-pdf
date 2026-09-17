package vn.fisca.pdfmaker.api;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicApiFoundationTest {

    @Test
    void inputDocumentShouldDefensivelyCopyContent() {
        byte[] source = "document".getBytes(StandardCharsets.UTF_8);

        InputDocument document =
                new InputDocument(source, "example.docx", "application/octet-stream");

        source[0] = 'X';

        assertThat(new String(
                document.content(),
                StandardCharsets.UTF_8
        )).isEqualTo("document");

        byte[] returnedContent = document.content();
        returnedContent[0] = 'Y';

        assertThat(new String(
                document.content(),
                StandardCharsets.UTF_8
        )).isEqualTo("document");

        assertThat(document.size()).isEqualTo(8);
        assertThat(document.fileName()).contains("example.docx");
        assertThat(document.mediaType()).contains("application/octet-stream");
    }

    @Test
    void renderRequestShouldUseSafeDefaults() {
        InputDocument input =
                InputDocument.of(
                        "content".getBytes(StandardCharsets.UTF_8)
                );

        RenderRequest request =
                RenderRequest.builder(input).build();

        assertThat(request.inputDocument()).isSameAs(input);
        assertThat(request.documentFormat())
                .isEqualTo(DocumentFormat.AUTO);
        assertThat(request.outputFormat())
                .isEqualTo(OutputFormat.PDF);
        assertThat(request.options())
                .isSameAs(RenderOptions.defaults());
    }

    @Test
    void renderRequestShouldAcceptExplicitConfiguration() {
        InputDocument input =
                InputDocument.of(
                        "docx".getBytes(StandardCharsets.UTF_8),
                        "report.docx"
                );

        RenderOptions options =
                RenderOptions.builder()
                        .failOnWarnings(true)
                        .build();

        RenderRequest request =
                RenderRequest.builder(input)
                        .documentFormat(DocumentFormat.DOCX)
                        .outputFormat(OutputFormat.PDF)
                        .options(options)
                        .build();

        assertThat(request.documentFormat())
                .isEqualTo(DocumentFormat.DOCX);

        assertThat(request.outputFormat())
                .isEqualTo(OutputFormat.PDF);

        assertThat(request.options().failOnWarnings())
                .isTrue();
    }

    @Test
    void defaultRenderOptionsShouldNotFailOnWarnings() {
        assertThat(RenderOptions.defaults().failOnWarnings())
                .isFalse();
    }

    @Test
    void renderResultShouldDefensivelyCopyOutputAndWarnings() {
        byte[] output = "%PDF-test".getBytes(StandardCharsets.UTF_8);

        List<RenderWarning> warnings =
                new ArrayList<>();

        warnings.add(
                new RenderWarning(
                        "FONT_SUBSTITUTED",
                        "Requested font was substituted"
                )
        );

        RenderMetadata metadata =
                new RenderMetadata(
                        DocumentFormat.DOCX,
                        OutputFormat.PDF,
                        1
                );

        RenderResult result =
                new RenderResult(
                        output,
                        OutputFormat.PDF,
                        metadata,
                        warnings
                );

        output[0] = 'X';
        warnings.clear();

        assertThat(new String(
                result.output(),
                StandardCharsets.UTF_8
        )).isEqualTo("%PDF-test");

        assertThat(result.warnings()).hasSize(1);
        assertThat(result.hasWarnings()).isTrue();
        assertThat(result.outputSize()).isEqualTo(9);

        assertThatThrownBy(() ->
                result.warnings().add(
                        new RenderWarning("OTHER", "Other warning")
                )
        ).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void renderWarningShouldExposeNormalizedValues() {
        RenderWarning warning =
                new RenderWarning(
                        "  TEST_WARNING  ",
                        "  Test warning message  "
                );

        assertThat(warning.code())
                .isEqualTo("TEST_WARNING");

        assertThat(warning.message())
                .isEqualTo("Test warning message");
    }

    @Test
    void renderMetadataShouldRejectInvalidPageCount() {
        assertThatThrownBy(() ->
                new RenderMetadata(
                        DocumentFormat.DOCX,
                        OutputFormat.PDF,
                        -1
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("pageCount must not be negative");
    }

    @Test
    void documentRendererShouldExposeDomainException() {
        InputDocument input =
                InputDocument.of(
                        "content".getBytes(StandardCharsets.UTF_8)
                );

        RenderRequest request =
                RenderRequest.builder(input).build();

        DocumentRenderer renderer = ignored -> {
            throw new RenderException("Rendering failed");
        };

        assertThatThrownBy(() -> renderer.render(request))
                .isInstanceOf(RenderException.class)
                .hasMessage("Rendering failed");
    }
}