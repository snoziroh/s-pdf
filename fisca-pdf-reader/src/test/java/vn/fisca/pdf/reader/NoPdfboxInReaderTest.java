package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The reader's production code and compile classpath must stay free of PDFBox/FontBox (they are test oracles only). */
class NoPdfboxInReaderTest {

    @Test
    void mainSourcesNeverMentionPdfboxOrFontbox() throws IOException {
        Path sources = Path.of("src", "main", "java");
        assertThat(sources).isDirectory();
        try (Stream<Path> files = Files.walk(sources)) {
            List<Path> java = files.filter(path -> path.toString().endsWith(".java")).toList();
            assertThat(java).hasSizeGreaterThan(20);
            for (Path file : java) {
                assertThat(Files.readString(file)).as(file.toString())
                        .doesNotContain("org.apache.pdfbox")
                        .doesNotContain("org.apache.fontbox")
                        .doesNotContain("vn.fisca.pdf.backend.pdfbox");
            }
        }
    }

    @Test
    void pomDeclaresPdfboxOnlyWithTestScope() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        int from = 0;
        int found = 0;
        while ((from = pom.indexOf("<groupId>org.apache.pdfbox</groupId>", from)) >= 0) {
            String dependency = pom.substring(from, pom.indexOf("</dependency>", from));
            assertThat(dependency).contains("<scope>test</scope>");
            from += 10;
            found++;
        }
        assertThat(found).isEqualTo(1);
        int adapter = pom.indexOf("<artifactId>fisca-pdf-backend-pdfbox</artifactId>");
        assertThat(pom.substring(adapter, pom.indexOf("</dependency>", adapter))).contains("<scope>test</scope>");
        assertThat(pom).doesNotContain("fontbox");
    }
}
