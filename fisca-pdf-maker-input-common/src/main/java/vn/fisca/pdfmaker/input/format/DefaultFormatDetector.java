package vn.fisca.pdfmaker.input.format;

import vn.fisca.pdfmaker.api.DocumentFormat;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Default source-independent document format detector.
 *
 * <p>OOXML files are detected by inspecting their ZIP package, including
 * {@code [Content_Types].xml} and the root {@code _rels/.rels}
 * relationship file.</p>
 *
 * <p>XML-family formats are inspected using the Java StAX API with DTD and
 * external-entity support disabled.</p>
 */
public final class DefaultFormatDetector implements FormatDetector {

    private static final int MAX_MARKUP_INSPECTION_BYTES =
            1_048_576;

    private static final int MAX_PACKAGE_METADATA_BYTES =
            1_048_576;

    private static final int MAX_ZIP_ENTRIES =
            4_096;

    private static final String CONTENT_TYPES_ENTRY =
            "[Content_Types].xml";

    private static final String ROOT_RELATIONSHIPS_ENTRY =
            "_rels/.rels";

    private static final String XHTML_NAMESPACE =
            "http://www.w3.org/1999/xhtml";

    private static final String XSL_FO_NAMESPACE =
            "http://www.w3.org/1999/XSL/Format";

    private static final String DOCX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "wordprocessingml.document.main+xml";

    private static final String XLSX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "spreadsheetml.sheet.main+xml";

    private static final String PPTX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "presentationml.presentation.main+xml";

    @Override
    public DocumentFormat detect(
            byte[] content,
            String fileName
    ) {
        Objects.requireNonNull(
                content,
                "content must not be null"
        );

        if (content.length == 0) {
            return DocumentFormat.UNKNOWN;
        }

        if (looksLikeZip(content)) {
            DocumentFormat ooxmlFormat =
                    detectOoxml(content);

            if (ooxmlFormat != DocumentFormat.UNKNOWN) {
                return ooxmlFormat;
            }

            return DocumentFormat.UNKNOWN;
        }

        DocumentFormat markupFormat =
                detectMarkup(content, fileName);

        if (markupFormat != DocumentFormat.UNKNOWN) {
            return markupFormat;
        }

        return DocumentFormat.UNKNOWN;
    }

    private DocumentFormat detectOoxml(byte[] content) {
        byte[] contentTypes = null;
        byte[] rootRelationships = null;
        int entryCount = 0;

        try (ZipInputStream zipInputStream =
                     new ZipInputStream(
                             new ByteArrayInputStream(content)
                     )) {

            ZipEntry entry;

            while ((entry = zipInputStream.getNextEntry())
                    != null) {

                entryCount++;

                if (entryCount > MAX_ZIP_ENTRIES) {
                    return DocumentFormat.UNKNOWN;
                }

                String entryName = normalizeZipEntryName(
                        entry.getName()
                );

                if (CONTENT_TYPES_ENTRY.equals(entryName)) {
                    contentTypes = readEntryBounded(
                            zipInputStream,
                            MAX_PACKAGE_METADATA_BYTES
                    );

                    if (contentTypes == null) {
                        return DocumentFormat.UNKNOWN;
                    }
                } else if (ROOT_RELATIONSHIPS_ENTRY.equals(
                        entryName
                )) {
                    rootRelationships = readEntryBounded(
                            zipInputStream,
                            MAX_PACKAGE_METADATA_BYTES
                    );

                    if (rootRelationships == null) {
                        return DocumentFormat.UNKNOWN;
                    }
                }

                zipInputStream.closeEntry();

                if (contentTypes != null
                        && rootRelationships != null) {
                    break;
                }
            }
        } catch (IOException exception) {
            return DocumentFormat.UNKNOWN;
        }

        if (contentTypes == null
                || rootRelationships == null) {
            return DocumentFormat.UNKNOWN;
        }

        OoxmlEvidence contentTypeEvidence =
                inspectContentTypes(contentTypes);

        if (contentTypeEvidence == null) {
            return DocumentFormat.UNKNOWN;
        }

        String officeDocumentTarget =
                inspectRootRelationships(
                        rootRelationships
                );

        if (officeDocumentTarget == null) {
            return DocumentFormat.UNKNOWN;
        }

        if (!contentTypeEvidence.mainPart()
                .equals(officeDocumentTarget)) {
            return DocumentFormat.UNKNOWN;
        }

        return contentTypeEvidence.format();
    }

    private OoxmlEvidence inspectContentTypes(
            byte[] contentTypes
    ) {
        XMLStreamReader reader = null;

        try {
            reader = createSecureXmlInputFactory()
                    .createXMLStreamReader(
                            new ByteArrayInputStream(
                                    contentTypes
                            )
                    );

            OoxmlEvidence detected = null;

            while (reader.hasNext()) {
                int event = reader.next();

                if (event != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }

                if (!"Override".equals(
                        reader.getLocalName()
                )) {
                    continue;
                }

                String partName = reader.getAttributeValue(
                        null,
                        "PartName"
                );

                String contentType = reader.getAttributeValue(
                        null,
                        "ContentType"
                );

                OoxmlEvidence candidate =
                        toOoxmlEvidence(
                                partName,
                                contentType
                        );

                if (candidate == null) {
                    continue;
                }

                if (detected != null
                        && !detected.equals(candidate)) {
                    return null;
                }

                detected = candidate;
            }

            return detected;
        } catch (XMLStreamException exception) {
            return null;
        } finally {
            closeXmlReader(reader);
        }
    }

    private String inspectRootRelationships(
            byte[] relationships
    ) {
        XMLStreamReader reader = null;

        try {
            reader = createSecureXmlInputFactory()
                    .createXMLStreamReader(
                            new ByteArrayInputStream(
                                    relationships
                            )
                    );

            String detectedTarget = null;

            while (reader.hasNext()) {
                int event = reader.next();

                if (event != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }

                if (!"Relationship".equals(
                        reader.getLocalName()
                )) {
                    continue;
                }

                String type = reader.getAttributeValue(
                        null,
                        "Type"
                );

                if (type == null
                        || !type.endsWith(
                        "/officeDocument"
                )) {
                    continue;
                }

                String target = reader.getAttributeValue(
                        null,
                        "Target"
                );

                if (target == null
                        || target.isBlank()) {
                    return null;
                }

                String normalizedTarget =
                        normalizePackagePart(target);

                if (detectedTarget != null
                        && !detectedTarget.equals(
                        normalizedTarget
                )) {
                    return null;
                }

                detectedTarget = normalizedTarget;
            }

            return detectedTarget;
        } catch (XMLStreamException exception) {
            return null;
        } finally {
            closeXmlReader(reader);
        }
    }

    private OoxmlEvidence toOoxmlEvidence(
            String partName,
            String contentType
    ) {
        if (partName == null
                || contentType == null) {
            return null;
        }

        String normalizedPart =
                normalizePackagePart(partName);

        return switch (contentType) {
            case DOCX_MAIN_CONTENT_TYPE ->
                    "/word/document.xml".equals(
                            normalizedPart
                    )
                            ? new OoxmlEvidence(
                            DocumentFormat.DOCX,
                            normalizedPart
                    )
                            : null;

            case XLSX_MAIN_CONTENT_TYPE ->
                    "/xl/workbook.xml".equals(
                            normalizedPart
                    )
                            ? new OoxmlEvidence(
                            DocumentFormat.XLSX,
                            normalizedPart
                    )
                            : null;

            case PPTX_MAIN_CONTENT_TYPE ->
                    "/ppt/presentation.xml".equals(
                            normalizedPart
                    )
                            ? new OoxmlEvidence(
                            DocumentFormat.PPTX,
                            normalizedPart
                    )
                            : null;

            default -> null;
        };
    }

    private DocumentFormat detectMarkup(
            byte[] content,
            String fileName
    ) {
        XmlRoot root = inspectXmlRoot(content);

        if (root != null) {
            if ("html".equalsIgnoreCase(
                    root.localName()
            )) {
                if (XHTML_NAMESPACE.equals(
                        root.namespaceUri()
                )) {
                    return DocumentFormat.XHTML;
                }

                return DocumentFormat.HTML;
            }

            if ("root".equalsIgnoreCase(
                    root.localName()
            )
                    && XSL_FO_NAMESPACE.equals(
                    root.namespaceUri()
            )) {
                return DocumentFormat.XSL_FO;
            }

            return DocumentFormat.XML;
        }

        String textualPrefix =
                decodeTextPrefix(content)
                        .stripLeading()
                        .toLowerCase(Locale.ROOT);

        if (looksLikeHtmlDocument(textualPrefix)) {
            return DocumentFormat.HTML;
        }

        if (hasHtmlFileExtension(fileName)
                && looksLikeMarkupFragment(
                textualPrefix
        )) {
            return DocumentFormat.HTML;
        }

        return DocumentFormat.UNKNOWN;
    }

    private XmlRoot inspectXmlRoot(byte[] content) {
        XMLStreamReader reader = null;

        try {
            reader = createSecureXmlInputFactory()
                    .createXMLStreamReader(
                            new ByteArrayInputStream(content)
                    );

            XmlRoot root = null;

            while (reader.hasNext()) {
                int event = reader.next();

                if (event
                        != XMLStreamConstants.START_ELEMENT
                        || root != null) {
                    continue;
                }

                String namespaceUri =
                        reader.getNamespaceURI();

                if (namespaceUri == null) {
                    namespaceUri = "";
                }

                root = new XmlRoot(
                        reader.getLocalName(),
                        namespaceUri
                );
            }

            return root;
        } catch (XMLStreamException exception) {
            return null;
        } finally {
            closeXmlReader(reader);
        }
    }

    private XMLInputFactory createSecureXmlInputFactory() {
        XMLInputFactory factory =
                XMLInputFactory.newFactory();

        factory.setProperty(
                XMLInputFactory.SUPPORT_DTD,
                false
        );

        factory.setProperty(
                XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,
                false
        );

        factory.setProperty(
                XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES,
                false
        );

        return factory;
    }

    private void closeXmlReader(
            XMLStreamReader reader
    ) {
        if (reader == null) {
            return;
        }

        try {
            reader.close();
        } catch (XMLStreamException ignored) {
            // Reader is already no longer required.
        }
    }

    private byte[] readEntryBounded(
            ZipInputStream inputStream,
            int maximumBytes
    ) throws IOException {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        byte[] buffer = new byte[8_192];
        int total = 0;
        int read;

        while ((read = inputStream.read(buffer)) != -1) {
            total = Math.addExact(total, read);

            if (total > maximumBytes) {
                return null;
            }

            output.write(buffer, 0, read);
        }

        return output.toByteArray();
    }

    private boolean looksLikeZip(byte[] content) {
        return content.length >= 4
                && content[0] == 0x50
                && content[1] == 0x4B
                && content[2] == 0x03
                && content[3] == 0x04;
    }

    private String normalizeZipEntryName(
            String entryName
    ) {
        if (entryName == null) {
            return "";
        }

        String normalized =
                entryName.replace('\\', '/');

        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }

        return normalized;
    }

    private String normalizePackagePart(
            String partName
    ) {
        String normalized =
                partName.trim().replace('\\', '/');

        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }

        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }

        return normalized;
    }

    private String decodeTextPrefix(byte[] content) {
        int length = Math.min(
                content.length,
                MAX_MARKUP_INSPECTION_BYTES
        );

        Charset charset = StandardCharsets.UTF_8;
        int offset = 0;

        if (length >= 3
                && Byte.toUnsignedInt(content[0]) == 0xEF
                && Byte.toUnsignedInt(content[1]) == 0xBB
                && Byte.toUnsignedInt(content[2]) == 0xBF) {

            charset = StandardCharsets.UTF_8;
            offset = 3;

        } else if (length >= 2
                && Byte.toUnsignedInt(content[0]) == 0xFE
                && Byte.toUnsignedInt(content[1]) == 0xFF) {

            charset = StandardCharsets.UTF_16BE;
            offset = 2;

        } else if (length >= 2
                && Byte.toUnsignedInt(content[0]) == 0xFF
                && Byte.toUnsignedInt(content[1]) == 0xFE) {

            charset = StandardCharsets.UTF_16LE;
            offset = 2;
        }

        return new String(
                content,
                offset,
                length - offset,
                charset
        );
    }

    private boolean looksLikeHtmlDocument(
            String text
    ) {
        if (text.contains("<!doctype html")) {
            return true;
        }

        int htmlIndex = text.indexOf("<html");

        if (htmlIndex < 0) {
            return false;
        }

        int boundaryIndex =
                htmlIndex + "<html".length();

        if (boundaryIndex >= text.length()) {
            return true;
        }

        char boundary =
                text.charAt(boundaryIndex);

        return Character.isWhitespace(boundary)
                || boundary == '>'
                || boundary == '/';
    }

    private boolean looksLikeMarkupFragment(
            String text
    ) {
        return text.startsWith("<")
                && text.contains(">");
    }

    private boolean hasHtmlFileExtension(
            String fileName
    ) {
        if (fileName == null
                || fileName.isBlank()) {
            return false;
        }

        String normalized =
                fileName.trim()
                        .toLowerCase(Locale.ROOT);

        return normalized.endsWith(".html")
                || normalized.endsWith(".htm");
    }

    private record XmlRoot(
            String localName,
            String namespaceUri
    ) {
    }

    private record OoxmlEvidence(
            DocumentFormat format,
            String mainPart
    ) {
    }
}