package vn.fisca.pdfmaker.input.format;

import vn.fisca.pdfmaker.api.DocumentFormat;

/**
 * Detects the logical document format of raw input data.
 *
 * <p>Implementations must inspect document content and must not rely solely
 * on a file-name extension.</p>
 *
 * <p>A file name may be used only as secondary evidence when the document
 * content is otherwise ambiguous.</p>
 */
public interface FormatDetector {

    /**
     * Detects a document format using document bytes and an optional source
     * file name.
     *
     * @param content raw document bytes
     * @param fileName optional original file name; may be {@code null}
     * @return detected format, or {@link DocumentFormat#UNKNOWN} when the
     *         format cannot be determined safely
     * @throws NullPointerException when {@code content} is {@code null}
     */
    DocumentFormat detect(byte[] content, String fileName);

    /**
     * Detects a document format without a file-name hint.
     *
     * @param content raw document bytes
     * @return detected format, or {@link DocumentFormat#UNKNOWN}
     */
    default DocumentFormat detect(byte[] content) {
        return detect(content, null);
    }
}