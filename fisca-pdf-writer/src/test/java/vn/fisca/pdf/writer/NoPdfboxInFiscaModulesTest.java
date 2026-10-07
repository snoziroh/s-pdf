package vn.fisca.pdf.writer;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the migration boundary: Fisca's own PDF modules and the backend abstraction must never reference PDFBox or
 * FontBox. PDFBox is allowed in this module's tests (as an oracle) and in fisca-pdf-backend-pdfbox only.
 */
class NoPdfboxInFiscaModulesTest {

    @Test
    void mainSourcesOfCoreApiAndWriterDoNotReferencePdfboxOrFontbox() throws IOException {
        for (String module : List.of("fisca-pdf-core", "fisca-font-engine", "fisca-pdf-backend-api", "fisca-pdf-writer",
                "fisca-pdf-maker-api")) {
            Path sources = Path.of("..", module, "src", "main", "java");
            assertThat(sources).as(module).isDirectory();
            try (Stream<Path> files = Files.walk(sources)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                    assertThat(Files.readString(file))
                            .as(file.toString())
                            .doesNotContain("org.apache.pdfbox")
                            .doesNotContain("org.apache.fontbox");
                }
            }
        }
    }

    @Test
    void writerPomDeclaresPdfboxOnlyInTestScope() throws IOException {
        for (String module : List.of("fisca-pdf-core", "fisca-pdf-backend-api")) {
            assertThat(Files.readString(Path.of("..", module, "pom.xml"))).as(module).doesNotContain("pdfbox");
        }
        String pom = Files.readString(Path.of("pom.xml"));
        int pdfbox = pom.indexOf("<artifactId>pdfbox</artifactId>");
        assertThat(pdfbox).isPositive();
        assertThat(pom.substring(pdfbox, pom.indexOf("</dependency>", pdfbox))).contains("<scope>test</scope>");
        assertThat(pom.indexOf("<artifactId>pdfbox</artifactId>", pdfbox + 1)).isNegative();
        assertThat(pom).doesNotContain("fontbox");
    }
}
