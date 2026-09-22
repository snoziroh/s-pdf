package vn.fisca.pdfmaker.core;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import vn.fisca.pdfmaker.api.DocumentFormat;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;

/**
 * Detects DOCX, XLSX and PPTX from package content, never from the file name.
 *
 * <p>The main part declared in {@code [Content_Types].xml} must agree with the
 * root {@code officeDocument} relationship in {@code _rels/.rels}. XML is read
 * with DTD and external-entity support disabled.</p>
 */
final class OoxmlFormatDetector {

    private static final int MAX_PACKAGE_METADATA_BYTES = 1_048_576;
    private static final int MAX_ZIP_ENTRIES = 4_096;

    private static final String CONTENT_TYPES_ENTRY = "[Content_Types].xml";
    private static final String ROOT_RELATIONSHIPS_ENTRY = "_rels/.rels";

    private static final String DOCX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "wordprocessingml.document.main+xml";
    private static final String XLSX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "spreadsheetml.sheet.main+xml";
    private static final String PPTX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument."
                    + "presentationml.presentation.main+xml";

    /**
     * @param content raw document bytes
     * @return DOCX, XLSX, PPTX or {@link DocumentFormat#UNKNOWN}
     */
    DocumentFormat detect(byte[] content) {
        Objects.requireNonNull(content, "content must not be null");

        if (!OoxmlPackageGuard.looksLikeZip(content)) {
            return DocumentFormat.UNKNOWN;
        }

        byte[] contentTypes = null;
        byte[] rootRelationships = null;
        int entryCount = 0;

        try (ZipArchiveInputStream zip = OoxmlPackageGuard.zipReader(content)) {
            ArchiveEntry entry;

            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > MAX_ZIP_ENTRIES) {
                    return DocumentFormat.UNKNOWN;
                }

                String name = normalizeZipEntryName(entry.getName());

                if (CONTENT_TYPES_ENTRY.equals(name)) {
                    contentTypes = readEntryBounded(zip);
                    if (contentTypes == null) {
                        return DocumentFormat.UNKNOWN;
                    }
                } else if (ROOT_RELATIONSHIPS_ENTRY.equals(name)) {
                    rootRelationships = readEntryBounded(zip);
                    if (rootRelationships == null) {
                        return DocumentFormat.UNKNOWN;
                    }
                }

                if (contentTypes != null && rootRelationships != null) {
                    break;
                }
            }
        } catch (IOException exception) {
            return DocumentFormat.UNKNOWN;
        }

        if (contentTypes == null || rootRelationships == null) {
            return DocumentFormat.UNKNOWN;
        }

        MainPart mainPart = inspectContentTypes(contentTypes);
        String officeDocumentTarget = inspectRootRelationships(rootRelationships);

        if (mainPart == null
                || officeDocumentTarget == null
                || !mainPart.partName().equals(officeDocumentTarget)) {
            return DocumentFormat.UNKNOWN;
        }

        return mainPart.format();
    }

    private MainPart inspectContentTypes(byte[] contentTypes) {
        XMLStreamReader reader = null;

        try {
            reader = createSecureXmlInputFactory().createXMLStreamReader(
                    new ByteArrayInputStream(contentTypes)
            );

            MainPart detected = null;

            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT
                        || !"Override".equals(reader.getLocalName())) {
                    continue;
                }

                MainPart candidate = toMainPart(
                        reader.getAttributeValue(null, "PartName"),
                        reader.getAttributeValue(null, "ContentType")
                );

                if (candidate == null) {
                    continue;
                }

                if (detected != null && !detected.equals(candidate)) {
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

    private String inspectRootRelationships(byte[] relationships) {
        XMLStreamReader reader = null;

        try {
            reader = createSecureXmlInputFactory().createXMLStreamReader(
                    new ByteArrayInputStream(relationships)
            );

            String detectedTarget = null;

            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT
                        || !"Relationship".equals(reader.getLocalName())) {
                    continue;
                }

                String type = reader.getAttributeValue(null, "Type");

                if (type == null || !type.endsWith("/officeDocument")) {
                    continue;
                }

                String target = reader.getAttributeValue(null, "Target");

                if (target == null || target.isBlank()) {
                    return null;
                }

                String normalizedTarget = normalizePackagePart(target);

                if (detectedTarget != null
                        && !detectedTarget.equals(normalizedTarget)) {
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

    private MainPart toMainPart(String partName, String contentType) {
        if (partName == null || contentType == null) {
            return null;
        }

        String part = normalizePackagePart(partName);

        DocumentFormat format = switch (contentType) {
            case DOCX_MAIN_CONTENT_TYPE ->
                    "/word/document.xml".equals(part) ? DocumentFormat.DOCX : null;
            case XLSX_MAIN_CONTENT_TYPE ->
                    "/xl/workbook.xml".equals(part) ? DocumentFormat.XLSX : null;
            case PPTX_MAIN_CONTENT_TYPE ->
                    "/ppt/presentation.xml".equals(part) ? DocumentFormat.PPTX : null;
            default -> null;
        };

        return format == null ? null : new MainPart(format, part);
    }

    private XMLInputFactory createSecureXmlInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        return factory;
    }

    private void closeXmlReader(XMLStreamReader reader) {
        if (reader == null) {
            return;
        }

        try {
            reader.close();
        } catch (XMLStreamException ignored) {
            // Reader is already no longer required.
        }
    }

    private byte[] readEntryBounded(ZipArchiveInputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8_192];
        int total = 0;
        int read;

        while ((read = input.read(buffer)) != -1) {
            total = Math.addExact(total, read);

            if (total > MAX_PACKAGE_METADATA_BYTES) {
                return null;
            }

            output.write(buffer, 0, read);
        }

        return output.toByteArray();
    }

    private String normalizeZipEntryName(String entryName) {
        if (entryName == null) {
            return "";
        }

        String normalized = entryName.replace('\\', '/');

        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }

        return normalized;
    }

    private String normalizePackagePart(String partName) {
        String normalized = partName.trim().replace('\\', '/');

        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }

        return normalized.startsWith("/") ? normalized : "/" + normalized;
    }

    private record MainPart(DocumentFormat format, String partName) {
    }
}
