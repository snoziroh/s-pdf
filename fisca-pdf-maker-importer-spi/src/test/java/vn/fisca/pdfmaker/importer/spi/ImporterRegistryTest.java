package vn.fisca.pdfmaker.importer.spi;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.model.document.ResolvedDocument;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ImporterRegistryTest {

    @Test
    void shouldRegisterImporterByFormat() {
        DocumentImporter docxImporter =
                importerFor(DocumentFormat.DOCX);

        ImporterRegistry registry =
                new ImporterRegistry(
                        List.of(docxImporter)
                );

        assertThat(
                registry.findImporter(
                        DocumentFormat.DOCX
                )
        ).contains(docxImporter);

        assertThat(
                registry.supports(
                        DocumentFormat.DOCX
                )
        ).isTrue();
    }

    @Test
    void shouldSupportMultipleFormatsPerImporter() {
        DocumentImporter markupImporter =
                importerFor(
                        DocumentFormat.HTML,
                        DocumentFormat.XHTML
                );

        ImporterRegistry registry =
                new ImporterRegistry(
                        List.of(markupImporter)
                );

        assertThat(registry.registeredFormats())
                .containsExactlyInAnyOrder(
                        DocumentFormat.HTML,
                        DocumentFormat.XHTML
                );

        assertThat(
                registry.findImporter(
                        DocumentFormat.HTML
                )
        ).contains(markupImporter);

        assertThat(
                registry.findImporter(
                        DocumentFormat.XHTML
                )
        ).contains(markupImporter);
    }

    @Test
    void shouldReturnEmptyWhenFormatHasNoImporter() {
        ImporterRegistry registry =
                new ImporterRegistry(List.of());

        assertThat(
                registry.findImporter(
                        DocumentFormat.DOCX
                )
        ).isEmpty();

        assertThat(
                registry.supports(
                        DocumentFormat.DOCX
                )
        ).isFalse();
    }

    @Test
    void shouldRejectDuplicateFormatRegistration() {
        DocumentImporter first =
                importerFor(DocumentFormat.DOCX);

        DocumentImporter second =
                importerFor(DocumentFormat.DOCX);

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new ImporterRegistry(
                                List.of(first, second)
                        )
                )
                .withMessageContaining(
                        "Multiple importers registered for format DOCX"
                );
    }

    @Test
    void shouldRejectAutoRegistration() {
        DocumentImporter importer =
                importerFor(DocumentFormat.AUTO);

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new ImporterRegistry(
                                List.of(importer)
                        )
                )
                .withMessageContaining(
                        "non-concrete format AUTO"
                );
    }

    @Test
    void shouldRejectUnknownRegistration() {
        DocumentImporter importer =
                importerFor(
                        DocumentFormat.UNKNOWN
                );

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new ImporterRegistry(
                                List.of(importer)
                        )
                )
                .withMessageContaining(
                        "non-concrete format UNKNOWN"
                );
    }

    @Test
    void shouldRejectImporterWithoutFormats() {
        DocumentImporter importer =
                importerFor();

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new ImporterRegistry(
                                List.of(importer)
                        )
                )
                .withMessageContaining(
                        "must support at least one format"
                );
    }

    @Test
    void shouldRejectNullImporter() {
        List<DocumentImporter> importers =
                new ArrayList<>();

        importers.add(null);

        assertThatNullPointerException()
                .isThrownBy(() ->
                        new ImporterRegistry(importers)
                )
                .withMessage(
                        "importers must not contain null"
                );
    }

    @Test
    void shouldDefensivelyCopyImporterList() {
        List<DocumentImporter> importers =
                new ArrayList<>();

        DocumentImporter importer =
                importerFor(DocumentFormat.XML);

        importers.add(importer);

        ImporterRegistry registry =
                new ImporterRegistry(importers);

        importers.clear();

        assertThat(registry.importers())
                .containsExactly(importer);

        assertThat(registry.supports(
                DocumentFormat.XML
        )).isTrue();
    }

    @Test
    void shouldNotRegisterAutoOrUnknownImplicitly() {
        DocumentImporter importer =
                importerFor(DocumentFormat.HTML);

        ImporterRegistry registry =
                new ImporterRegistry(
                        List.of(importer)
                );

        assertThat(registry.supports(
                DocumentFormat.AUTO
        )).isFalse();

        assertThat(registry.supports(
                DocumentFormat.UNKNOWN
        )).isFalse();
    }

    private static DocumentImporter importerFor(
            DocumentFormat... formats
    ) {
        return new TestImporter(
                Set.of(formats)
        );
    }

    private record TestImporter(
            Set<DocumentFormat> supportedFormats
    ) implements DocumentImporter {

        @Override
        public ResolvedDocument importDocument(
                ImportRequest request
        ) throws ImportException {
            throw new AssertionError(
                    "Import is not used by registry tests"
            );
        }
    }
}