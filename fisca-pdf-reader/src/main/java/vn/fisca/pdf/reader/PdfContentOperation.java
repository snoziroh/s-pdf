package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfObject;

import java.util.List;
import java.util.Objects;

/**
 * One operator of a content stream with its operands, in order. For {@code BI} (an inline image) the operator is
 * reported as {@code "BI"} with no operands and {@link #inlineImage()} set; for every other operator it is null.
 */
public record PdfContentOperation(String operator, List<PdfObject> operands, PdfInlineImage inlineImage) {

    public PdfContentOperation {
        Objects.requireNonNull(operator, "operator");
        operands = List.copyOf(operands);
    }

    public PdfContentOperation(String operator, List<PdfObject> operands) {
        this(operator, operands, null);
    }
}
