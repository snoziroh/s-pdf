package vn.fisca.font;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The engine reads fonts itself: no PDFBox, FontBox, POI or AWT in production code, and no compile dependencies. */
class NoPdfboxInFiscaFontEngineTest {

    @Test
    void mainSourcesUseOnlyTheJdkWithoutAwt() throws IOException {
        Path sources = Path.of("src", "main", "java");
        assertThat(sources).isDirectory();
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file);
                for (String forbidden : List.of("org.apache.", "java.awt", "javax.swing", "sun.font")) {
                    assertThat(text).as(file + " must not reference " + forbidden).doesNotContain(forbidden);
                }
            }
        }
    }

    @Test
    void pomHasNoDependencyOutsideTestScope() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        String dependencies = pom.substring(pom.indexOf("<dependencies>"), pom.indexOf("</dependencies>"));
        int count = 0;
        for (String block : dependencies.split("<dependency>")) {
            if (!block.contains("<artifactId>")) {
                continue;
            }
            count++;
            assertThat(block).as(block).contains("<scope>test</scope>");
        }
        assertThat(count).isEqualTo(3);
    }
}
