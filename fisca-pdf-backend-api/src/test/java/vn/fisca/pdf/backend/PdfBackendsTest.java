package vn.fisca.pdf.backend;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Provider lookup, driven through the context class loader so each case controls exactly which services exist. */
class PdfBackendsTest {

    private final ClassLoader original = Thread.currentThread().getContextClassLoader();

    @AfterEach
    void restoreLoader() {
        Thread.currentThread().setContextClassLoader(original);
    }

    public static final class PdfboxProvider implements PdfBackendProvider {
        static final PdfBackend BACKEND = () -> null;

        @Override
        public PdfBackendType type() {
            return PdfBackendType.PDFBOX;
        }

        @Override
        public PdfBackend create() {
            return BACKEND;
        }
    }

    public static final class SecondPdfboxProvider implements PdfBackendProvider {
        @Override
        public PdfBackendType type() {
            return PdfBackendType.PDFBOX;
        }

        @Override
        public PdfBackend create() {
            return PdfboxProvider.BACKEND;
        }
    }

    public static final class MissingLibraryProvider implements PdfBackendProvider {
        @Override
        public PdfBackendType type() {
            return PdfBackendType.FISCA;
        }

        @Override
        public PdfBackend create() {
            throw new NoClassDefFoundError("org/apache/pdfbox/pdmodel/PDDocument");
        }
    }

    private void services(Path directory, String... providers) throws IOException {
        Path file = directory.resolve("META-INF/services/" + PdfBackendProvider.class.getName());
        Files.createDirectories(file.getParent());
        Files.writeString(file, String.join("\n", providers));
        Thread.currentThread().setContextClassLoader(
                new URLClassLoader(new URL[] {directory.toUri().toURL()}, original));
    }

    @Test
    void selectsTheProviderOfTheRequestedTypeOnly(@TempDir Path directory) throws IOException {
        services(directory, PdfboxProvider.class.getName());

        assertThat(PdfBackends.create(PdfBackendType.PDFBOX)).isSameAs(PdfboxProvider.BACKEND);
        assertThatThrownBy(() -> PdfBackends.create(PdfBackendType.FISCA))
                .isInstanceOf(PdfBackendUnavailableException.class)
                .hasMessageContaining("Fisca backend is not available on the runtime classpath");
    }

    @Test
    void missingProviderIsReportedAsUnavailableWithAnActionableMessage() {
        assertThatThrownBy(() -> PdfBackends.create(PdfBackendType.PDFBOX))
                .isInstanceOf(PdfBackendUnavailableException.class)
                .hasMessageContaining("PDFBox backend is not available on the runtime classpath")
                .hasMessageContaining("fisca-pdf-backend-pdfbox")
                .satisfies(error -> assertThat(((PdfBackendUnavailableException) error).type())
                        .isEqualTo(PdfBackendType.PDFBOX));
    }

    @Test
    void twoProvidersForOneTypeFailInsteadOfDependingOnOrder(@TempDir Path directory) throws IOException {
        services(directory, PdfboxProvider.class.getName(), SecondPdfboxProvider.class.getName());

        assertThatThrownBy(() -> PdfBackends.create(PdfBackendType.PDFBOX))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PdfboxProvider.class.getName())
                .hasMessageContaining(SecondPdfboxProvider.class.getName());
    }

    @Test
    void linkageErrorsFromTheBackendAreNotLeakedToCallers(@TempDir Path directory) throws IOException {
        services(directory, MissingLibraryProvider.class.getName());

        assertThatThrownBy(() -> PdfBackends.create(PdfBackendType.FISCA))
                .isInstanceOf(PdfBackendUnavailableException.class)
                .hasCauseInstanceOf(NoClassDefFoundError.class);
    }

    @Test
    void unloadableProviderClassIsSkippedAndOthersStayUsable(@TempDir Path directory) throws IOException {
        services(directory, "vn.fisca.does.not.Exist", PdfboxProvider.class.getName());

        assertThat(PdfBackends.create(PdfBackendType.PDFBOX)).isSameAs(PdfboxProvider.BACKEND);
    }
}
