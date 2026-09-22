package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A10: {@code -Pworkflow-deps} is only evidence of compatibility if the suite
 * really runs on the jars workflow-module resolves. The build passes the
 * versions it pinned (system property set from the pom); this test checks
 * that each class is loaded from that artifact's jar at that version, so a
 * mediation change or a stray {@code poi-ooxml-lite} cannot slip in unseen.
 */
class WorkflowDependencyVersionsTest {

    /** A class that only the artifact ships, per artifactId used in the pom property. */
    private static final Map<String, String> PROBES = Map.ofEntries(
            Map.entry("poi", "org.apache.poi.ss.usermodel.Workbook"),
            Map.entry("poi-ooxml", "org.apache.poi.xssf.usermodel.XSSFWorkbook"),
            Map.entry("poi-ooxml-full", "org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDocument1"),
            Map.entry("pdfbox", "org.apache.pdfbox.pdmodel.PDDocument"),
            Map.entry("pdfbox-io", "org.apache.pdfbox.io.RandomAccessRead"),
            Map.entry("fontbox", "org.apache.fontbox.ttf.TrueTypeFont"),
            Map.entry("commons-codec", "org.apache.commons.codec.binary.Hex"),
            Map.entry("commons-collections4", "org.apache.commons.collections4.ListValuedMap"),
            Map.entry("commons-compress", "org.apache.commons.compress.archivers.zip.ZipArchiveInputStream"),
            Map.entry("commons-io", "org.apache.commons.io.IOUtils"),
            Map.entry("commons-lang3", "org.apache.commons.lang3.StringUtils"),
            Map.entry("commons-logging", "org.apache.commons.logging.LogFactory"),
            Map.entry("log4j-api", "org.apache.logging.log4j.LogManager"),
            Map.entry("xmlbeans", "org.apache.xmlbeans.XmlObject"));

    @Test
    void testClasspathHasTheVersionsTheBuildPinned() throws Exception {
        Map<String, String> expected = expectedVersions();
        assertThat(expected).as("versions passed by the pom").containsKeys("poi", "pdfbox");

        for (Map.Entry<String, String> entry : expected.entrySet()) {
            String artifact = entry.getKey();
            assertThat(PROBES).as("probe class for " + artifact).containsKey(artifact);
            Path jar = jarOf(Class.forName(PROBES.get(artifact), false, getClass().getClassLoader()));

            assertThat(jar.getFileName().toString()).as(artifact + " jar").isEqualTo(artifact + "-" + entry.getValue() + ".jar");
            assertThat(implementationVersion(jar)).as(artifact + " manifest").isEqualTo(entry.getValue());
        }
    }

    private static Map<String, String> expectedVersions() {
        String property = System.getProperty("fisca.pdfmaker.expectedDependencyVersions", "");
        Map<String, String> versions = new LinkedHashMap<>();
        Arrays.stream(property.split(","))
                .map(String::strip)
                .filter(pair -> !pair.isEmpty())
                .forEach(pair -> {
                    String[] parts = pair.split("=", 2);
                    versions.put(parts[0].strip(), parts[1].strip());
                });
        return versions;
    }

    private static Path jarOf(Class<?> type) throws URISyntaxException {
        CodeSource source = type.getProtectionDomain().getCodeSource();
        assertThat(source).as("code source of " + type.getName()).isNotNull();
        return Path.of(source.getLocation().toURI());
    }

    private static String implementationVersion(Path jar) throws Exception {
        try (JarFile file = new JarFile(jar.toFile())) {
            Manifest manifest = file.getManifest();
            String main = manifest.getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
            if (main != null) {
                return main;
            }
            // xmlbeans records it in a per-package section only.
            return manifest.getEntries().values().stream()
                    .map(section -> section.getValue(Attributes.Name.IMPLEMENTATION_VERSION))
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
    }
}
