package vn.fisca.pdfmaker.api.exception;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExceptionHierarchyTest {

    @Test
    void baseExceptionShouldBeACheckedException() {
        assertThat(FiscaPdfMakerException.class.getSuperclass())
                .isEqualTo(Exception.class);
    }

    @Test
    void allTopLevelDomainExceptionsShouldExtendFiscaPdfMakerException() {
        List<FiscaPdfMakerException> exceptions = List.of(
                new UnsupportedFormatException("unsupported"),
                new ImportException("import failed"),
                new FontException("font failed"),
                new LayoutException("layout failed"),
                new RenderException("render failed"),
                new ResourceException("resource failed"),
                new ValidationException("validation failed"),
                new DocumentSecurityException("security violation")
        );

        assertThat(exceptions)
                .allSatisfy(exception ->
                        assertThat(exception)
                                .isInstanceOf(FiscaPdfMakerException.class));
    }

    @Test
    void fontNotFoundExceptionShouldExtendFontException() {
        FontNotFoundException exception =
                new FontNotFoundException("Font family was not found");

        assertThat(exception)
                .isInstanceOf(FontException.class)
                .isInstanceOf(FiscaPdfMakerException.class);
    }

    @Test
    void exceptionShouldPreserveMessage() {
        ValidationException exception =
                new ValidationException("Invalid render request");

        assertThat(exception.getMessage())
                .isEqualTo("Invalid render request");
    }

    @Test
    void exceptionShouldPreserveCause() {
        IllegalStateException cause =
                new IllegalStateException("Underlying parser failure");

        ImportException exception =
                new ImportException("Unable to import document", cause);

        assertThat(exception.getMessage())
                .isEqualTo("Unable to import document");

        assertThat(exception.getCause())
                .isSameAs(cause);
    }
}