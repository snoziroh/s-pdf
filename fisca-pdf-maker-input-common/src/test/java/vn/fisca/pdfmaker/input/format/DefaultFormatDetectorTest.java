package vn.fisca.pdfmaker.input.format;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultFormatDetectorTest {

    private static final String DOCX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "wordprocessingml.document.main+xml";

    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "spreadsheetml.sheet.main+xml";

    private static final String PPTX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "presentationml.presentation.main+xml";

    private final FormatDetector detector =
            new DefaultFormatDetector();

    @Test
    void shouldDetectDocxFromPackageContent()
            throws IOException {

        byte[] content = createOoxmlPackage(
                "/word/document.xml",
                DOCX_CONTENT_TYPE,
                "word/document.xml",
                true
        );

        assertThat(
                detector.detect(
                        content,
                        "something.bin"
                )
        ).isEqualTo(DocumentFormat.DOCX);
    }

    @Test
    void shouldDetectXlsxFromPackageContent()
            throws IOException {

        byte[] content = createOoxmlPackage(
                "/xl/workbook.xml",
                XLSX_CONTENT_TYPE,
                "xl/workbook.xml",
                true
        );

        assertThat(
                detector.detect(
                        content,
                        "something.zip"
                )
        ).isEqualTo(DocumentFormat.XLSX);
    }

    @Test
    void shouldDetectPptxFromPackageContent()
            throws IOException {

        byte[] content = createOoxmlPackage(
                "/ppt/presentation.xml",
                PPTX_CONTENT_TYPE,
                "ppt/presentation.xml",
                true
        );

        assertThat(
                detector.detect(
                        content,
                        "presentation.data"
                )
        ).isEqualTo(DocumentFormat.PPTX);
    }

    @Test
    void shouldNotTrustOoxmlExtensionAlone() {
        byte[] html = """
                <!DOCTYPE html>
                <html>
                <body>Hello</body>
                </html>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(
                detector.detect(
                        html,
                        "fake.docx"
                )
        ).isEqualTo(DocumentFormat.HTML);
    }

    @Test
    void shouldRequireRootOfficeDocumentRelationship()
            throws IOException {

        byte[] content = createOoxmlPackage(
                "/word/document.xml",
                DOCX_CONTENT_TYPE,
                "word/document.xml",
                false
        );

        assertThat(
                detector.detect(
                        content,
                        "document.docx"
                )
        ).isEqualTo(DocumentFormat.UNKNOWN);
    }

    @Test
    void shouldRejectInconsistentOoxmlRelationship()
            throws IOException {

        byte[] content = createOoxmlPackage(
                "/word/document.xml",
                DOCX_CONTENT_TYPE,
                "xl/workbook.xml",
                true
        );

        assertThat(
                detector.detect(
                        content,
                        "document.docx"
                )
        ).isEqualTo(DocumentFormat.UNKNOWN);
    }

    @Test
    void shouldDetectHtmlFromDoctype() {
        byte[] content = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                    <title>Example</title>
                </head>
                <body>
                    <br>
                </body>
                </html>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.HTML);
    }

    @Test
    void shouldDetectHtmlEvenWhenNotWellFormedXml() {
        byte[] content = """
                <html>
                <body>
                <p>Hello
                <br>
                </body>
                </html>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.HTML);
    }

    @Test
    void shouldDetectXhtmlFromNamespace() {
        byte[] content = """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                    <head>
                        <title>Example</title>
                    </head>
                    <body>
                        <p>Hello</p>
                    </body>
                </html>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.XHTML);
    }

    @Test
    void shouldDetectGenericXml() {
        byte[] content = """
                <?xml version="1.0" encoding="UTF-8"?>
                <invoice>
                    <number>INV-001</number>
                </invoice>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.XML);
    }

    @Test
    void shouldDetectXslFoFromNamespace() {
        byte[] content = """
                <?xml version="1.0" encoding="UTF-8"?>
                <fo:root
                    xmlns:fo="http://www.w3.org/1999/XSL/Format">
                    <fo:layout-master-set/>
                    <fo:page-sequence
                        master-reference="main">
                        <fo:flow
                            flow-name="xsl-region-body">
                            <fo:block>
                                Hello
                            </fo:block>
                        </fo:flow>
                    </fo:page-sequence>
                </fo:root>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.XSL_FO);
    }

    @Test
    void shouldPreferContentOverXmlExtension() {
        byte[] content = """
                <html>
                    <body>Hello</body>
                </html>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(
                detector.detect(
                        content,
                        "wrong.xml"
                )
        ).isEqualTo(DocumentFormat.HTML);
    }

    @Test
    void shouldUseHtmlExtensionOnlyAsSecondaryEvidence() {
        byte[] content = """
                <p>Hello <strong>world</strong>
                """.getBytes(StandardCharsets.UTF_8);

        assertThat(
                detector.detect(
                        content,
                        "fragment.html"
                )
        ).isEqualTo(DocumentFormat.HTML);
    }

    @Test
    void shouldPreferWellFormedXmlOverHtmlExtension() {
        byte[] content = """
            <p>Hello <strong>world</strong></p>
            """.getBytes(StandardCharsets.UTF_8);

        assertThat(
                detector.detect(
                        content,
                        "fragment.html"
                )
        ).isEqualTo(DocumentFormat.XML);
    }

    @Test
    void shouldNotTreatPlainTextAsHtmlFromExtension() {
        byte[] content =
                "This is plain text."
                        .getBytes(
                                StandardCharsets.UTF_8
                        );

        assertThat(
                detector.detect(
                        content,
                        "fake.html"
                )
        ).isEqualTo(DocumentFormat.UNKNOWN);
    }

    @Test
    void shouldDetectUtf8BomXml() {
        byte[] xml = """
                <?xml version="1.0"?>
                <document>
                    <value>1</value>
                </document>
                """.getBytes(StandardCharsets.UTF_8);

        byte[] content =
                new byte[xml.length + 3];

        content[0] = (byte) 0xEF;
        content[1] = (byte) 0xBB;
        content[2] = (byte) 0xBF;

        System.arraycopy(
                xml,
                0,
                content,
                3,
                xml.length
        );

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.XML);
    }

    @Test
    void shouldReturnUnknownForBinaryData() {
        byte[] content = {
                0x00,
                0x01,
                0x02,
                0x03,
                0x04,
                0x05
        };

        assertThat(detector.detect(content))
                .isEqualTo(DocumentFormat.UNKNOWN);
    }

    @Test
    void shouldReturnUnknownForEmptyInput() {
        assertThat(detector.detect(new byte[0]))
                .isEqualTo(DocumentFormat.UNKNOWN);
    }

    private byte[] createOoxmlPackage(
            String partName,
            String contentType,
            String relationshipTarget,
            boolean includeRelationship
    ) throws IOException {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        try (ZipOutputStream zip =
                     new ZipOutputStream(output)) {

            String contentTypes = """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Types
                        xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                        <Override
                            PartName="%s"
                            ContentType="%s"/>
                    </Types>
                    """.formatted(
                    partName,
                    contentType
            );

            writeZipEntry(
                    zip,
                    "[Content_Types].xml",
                    contentTypes
            );

            if (includeRelationship) {
                String relationships = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <Relationships
                            xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                            <Relationship
                                Id="rId1"
                                Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument"
                                Target="%s"/>
                        </Relationships>
                        """.formatted(
                        relationshipTarget
                );

                writeZipEntry(
                        zip,
                        "_rels/.rels",
                        relationships
                );
            }

            writeZipEntry(
                    zip,
                    normalizeTestPartName(partName),
                    "<document/>"
            );
        }

        return output.toByteArray();
    }

    private void writeZipEntry(
            ZipOutputStream zip,
            String name,
            String content
    ) throws IOException {

        ZipEntry entry = new ZipEntry(name);

        zip.putNextEntry(entry);

        zip.write(
                content.getBytes(
                        StandardCharsets.UTF_8
                )
        );

        zip.closeEntry();
    }

    private String normalizeTestPartName(
            String partName
    ) {
        if (partName.startsWith("/")) {
            return partName.substring(1);
        }

        return partName;
    }
}