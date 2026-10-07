package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The basic fields of the document information dictionary (trailer /Info). Text fields are decoded
 * ({@link PdfTextStrings}); a missing field is {@code null}. Dates are kept as the raw string and, best effort, parsed.
 */
public record PdfDocumentInfo(String title, String author, String subject, String keywords, String creator,
                              String producer, String creationDateRaw, String modDateRaw, PdfDictionary raw) {

    private static final Pattern DATE = Pattern.compile(
            "D:(\\d{4})(\\d{2})?(\\d{2})?(\\d{2})?(\\d{2})?(\\d{2})?([Zz+-])?(?:(\\d{2})(?:'?(\\d{2})'?)?)?");

    public static PdfDocumentInfo empty() {
        return new PdfDocumentInfo(null, null, null, null, null, null, null, null, PdfDictionary.empty());
    }

    public Optional<OffsetDateTime> creationDate() {
        return parseDate(creationDateRaw);
    }

    public Optional<OffsetDateTime> modDate() {
        return parseDate(modDateRaw);
    }

    /** Best-effort parse of {@code D:YYYYMMDDHHmmSSOHH'mm'}; empty when the value does not follow the format. */
    static Optional<OffsetDateTime> parseDate(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        Matcher m = DATE.matcher(raw.trim());
        if (!m.matches()) {
            return Optional.empty();
        }
        try {
            LocalDateTime local = LocalDateTime.of(Integer.parseInt(m.group(1)), part(m.group(2), 1), part(m.group(3), 1),
                    part(m.group(4), 0), part(m.group(5), 0), part(m.group(6), 0));
            ZoneOffset offset = ZoneOffset.UTC;
            String sign = m.group(7);
            if (sign != null && !sign.equalsIgnoreCase("Z")) {
                int seconds = (part(m.group(8), 0) * 60 + part(m.group(9), 0)) * 60;
                offset = ZoneOffset.ofTotalSeconds("-".equals(sign) ? -seconds : seconds);
            }
            return Optional.of(local.atOffset(offset));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static int part(String group, int fallback) {
        return group == null ? fallback : Integer.parseInt(group);
    }
}
