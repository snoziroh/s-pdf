package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfObject;

import java.util.List;
import java.util.Objects;

/**
 * One operator of a content stream with its operands, in order. For {@code BI} (an inline image) the operator is
 * reported as {@code "BI"} with no operands and {@link #inlineImage()} set; for every other operator it is null.
 *
 * <p>{@code end} is the offset in the parsed bytes just past the operator (past {@code EI} for an inline image), or
 * -1 when the operation was not parsed from bytes. An operation's bytes run from the previous operation's end (or 0)
 * to its own end, so a caller can replace one operation and copy everything else unchanged.
 */
public record PdfContentOperation(String operator, List<PdfObject> operands, PdfInlineImage inlineImage, long end) {

    public PdfContentOperation {
        Objects.requireNonNull(operator, "operator");
        operands = List.copyOf(operands);
    }

    public PdfContentOperation(String operator, List<PdfObject> operands, PdfInlineImage inlineImage) {
        this(operator, operands, inlineImage, -1);
    }

    public PdfContentOperation(String operator, List<PdfObject> operands) {
        this(operator, operands, null, -1);
    }
}
