package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;

/**
 * Edits the document information dictionary ({@code /Info}) of an output document. Nothing is added or changed
 * implicitly: a document opened with {@link PdfManipulation#edit} keeps every source entry (including custom keys such
 * as /Company) and its /Producer until a setter or {@link #remove} says otherwise, and /ModDate is never stamped with
 * the current time, so output stays deterministic. XMP metadata is not read, written or synchronized.
 *
 * <p>Text is stored as PDFDocEncoding-compatible Latin-1 when every character is below U+0080, otherwise as UTF-16BE
 * with a byte-order mark.
 */
public final class PdfMetadataEditor {

    private final Map<PdfName, PdfObject> info;

    PdfMetadataEditor(Map<PdfName, PdfObject> info) {
        this.info = info;
    }

    public PdfMetadataEditor title(String value) {
        return set("Title", value);
    }

    public PdfMetadataEditor author(String value) {
        return set("Author", value);
    }

    public PdfMetadataEditor subject(String value) {
        return set("Subject", value);
    }

    public PdfMetadataEditor keywords(String value) {
        return set("Keywords", value);
    }

    public PdfMetadataEditor creator(String value) {
        return set("Creator", value);
    }

    public PdfMetadataEditor producer(String value) {
        return set("Producer", value);
    }

    public PdfMetadataEditor creationDate(OffsetDateTime value) {
        return setDate("CreationDate", value);
    }

    public PdfMetadataEditor modificationDate(OffsetDateTime value) {
        return setDate("ModDate", value);
    }

    /** A custom text entry, e.g. {@code custom("Company", "Fisca")}. */
    public PdfMetadataEditor custom(String key, String value) {
        return set(key, value);
    }

    /** Removes an entry (standard or custom); a missing entry is not an error. */
    public PdfMetadataEditor remove(String key) {
        Objects.requireNonNull(key, "key");
        info.remove(PdfName.of(key));
        return this;
    }

    /** Removes every entry, standard and custom. */
    public PdfMetadataEditor clear() {
        info.clear();
        return this;
    }

    /** The text of an entry, or {@code null}. */
    public String get(String key) {
        return info.get(PdfName.of(key)) instanceof PdfString string
                ? vn.fisca.pdf.reader.PdfTextStrings.decode(string.bytes()) : null;
    }

    public boolean contains(String key) {
        return info.containsKey(PdfName.of(key));
    }

    private PdfMetadataEditor set(String key, String value) {
        Objects.requireNonNull(key, "key");
        if (value == null) {
            return remove(key);
        }
        info.put(PdfName.of(key), text(value));
        return this;
    }

    private PdfMetadataEditor setDate(String key, OffsetDateTime value) {
        if (value == null) {
            return remove(key);
        }
        int offset = value.getOffset().getTotalSeconds();
        String zone = offset == 0 ? "Z" : "%s%02d'%02d'".formatted(offset < 0 ? "-" : "+",
                Math.abs(offset) / 3600, Math.abs(offset) / 60 % 60);
        String raw = "D:%04d%02d%02d%02d%02d%02d%s".formatted(value.getYear(), value.getMonthValue(),
                value.getDayOfMonth(), value.getHour(), value.getMinute(), value.getSecond(), zone);
        info.put(PdfName.of(key), PdfString.ofLatin1(raw));
        return this;
    }

    static PdfString text(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) >= 0x80) {
                byte[] utf16 = value.getBytes(StandardCharsets.UTF_16BE);
                byte[] bytes = new byte[utf16.length + 2];
                bytes[0] = (byte) 0xFE;
                bytes[1] = (byte) 0xFF;
                System.arraycopy(utf16, 0, bytes, 2, utf16.length);
                return PdfString.ofBytes(bytes);
            }
        }
        return PdfString.ofLatin1(value);
    }
}
