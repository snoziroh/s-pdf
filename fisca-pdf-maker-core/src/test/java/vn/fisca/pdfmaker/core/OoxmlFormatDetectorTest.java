package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class OoxmlFormatDetectorTest {

    private static final String DOCX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "wordprocessingml.document.main+xml";

    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "spreadsheetml.sheet.main+xml";

    private static final String PPTX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "presentationml.presentation.main+xml";

    private final OoxmlFormatDetector detector = new OoxmlFormatDetector();

    @Test
    void detectsEachOfficeFormatFromPackageContent() throws IOException {
        assertThat(detector.detect(createOoxmlPackage(
                "/word/document.xml", DOCX_CONTENT_TYPE, "word/document.xml", true
        ))).isEqualTo(DocumentFormat.DOCX);
        assertThat(detector.detect(createOoxmlPackage(
                "/xl/workbook.xml", XLSX_CONTENT_TYPE, "xl/workbook.xml", true
        ))).isEqualTo(DocumentFormat.XLSX);
        assertThat(detector.detect(createOoxmlPackage(
                "/ppt/presentation.xml", PPTX_CONTENT_TYPE, "ppt/presentation.xml", true
        ))).isEqualTo(DocumentFormat.PPTX);
    }

    @Test
    void requiresRootOfficeDocumentRelationship() throws IOException {
        assertThat(detector.detect(createOoxmlPackage(
                "/word/document.xml", DOCX_CONTENT_TYPE, "word/document.xml", false
        ))).isEqualTo(DocumentFormat.UNKNOWN);
    }

    @Test
    void rejectsInconsistentRelationship() throws IOException {
        assertThat(detector.detect(createOoxmlPackage(
                "/word/document.xml", DOCX_CONTENT_TYPE, "xl/workbook.xml", true
        ))).isEqualTo(DocumentFormat.UNKNOWN);
    }

    @Test
    void returnsUnknownForNonPackageInput() {
        assertThat(detector.detect(new byte[0])).isEqualTo(DocumentFormat.UNKNOWN);
        assertThat(detector.detect(new byte[]{0, 1, 2, 3, 4, 5}))
                .isEqualTo(DocumentFormat.UNKNOWN);
        assertThat(detector.detect("<html><body>Hello</body></html>"
                .getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DocumentFormat.UNKNOWN);
    }

    private byte[] createOoxmlPackage(
            String partName,
            String contentType,
            String relationshipTarget,
            boolean includeRelationship
    ) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            writeZipEntry(zip, "[Content_Types].xml", """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                        <Override PartName="%s" ContentType="%s"/>
                    </Types>
                    """.formatted(partName, contentType));

            if (includeRelationship) {
                writeZipEntry(zip, "_rels/.rels", """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                            <Relationship Id="rId1"
                                Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument"
                                Target="%s"/>
                        </Relationships>
                        """.formatted(relationshipTarget));
            }

            writeZipEntry(zip, partName.substring(1), "<document/>");
        }

        return output.toByteArray();
    }

    private void writeZipEntry(ZipOutputStream zip, String name, String content)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
