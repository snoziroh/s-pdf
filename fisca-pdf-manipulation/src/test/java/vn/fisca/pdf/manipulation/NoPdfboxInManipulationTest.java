package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The manipulation module production code and compile classpath must stay free of PDFBox/FontBox (test oracles only). */
class NoPdfboxInManipulationTest {

    private static final Pattern IMPORT = Pattern.compile("^import (static )?([\\w.]+);", Pattern.MULTILINE);

    @Test
    void mainSourcesNeverMentionPdfboxOrFontbox() throws IOException {
        Path sources = Path.of("src", "main", "java");
        assertThat(sources).isDirectory();
        try (Stream<Path> files = Files.walk(sources)) {
            List<Path> java = files.filter(path -> path.toString().endsWith(".java")).toList();
            assertThat(java).hasSizeGreaterThan(8);
            for (Path file : java) {
                assertThat(Files.readString(file)).as(file.toString())
                        .doesNotContain("org.apache.pdfbox")
                        .doesNotContain("org.apache.fontbox")
                        .doesNotContain("vn.fisca.pdf.backend.pdfbox");
            }
        }
    }

    @Test
    void mainSourcesImportOnlyTheJdkAndFiscaCoreReaderWriter() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src", "main", "java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = IMPORT.matcher(Files.readString(file));
                while (matcher.find()) {
                    String imported = matcher.group(2);
                    assertThat(imported).as(file + " imports " + imported).matches(
                            "javax?\\..*|vn\\.fisca\\.pdf\\.(core|reader|writer|extract|manipulation)\\..*");
                }
            }
        }
    }

    @Test
    void pomDeclaresPdfboxOnlyWithTestScopeAndNoOtherPdfLibrary() throws IOException {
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
        assertThat(pom).doesNotContain("fontbox").doesNotContain("itext").doesNotContain("openpdf")
                .doesNotContain("qpdf").doesNotContain("ghostscript");
    }
}
