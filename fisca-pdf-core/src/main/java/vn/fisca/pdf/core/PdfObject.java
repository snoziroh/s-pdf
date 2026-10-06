package vn.fisca.pdf.core;

/** A PDF object as defined by ISO 32000-1 section 7.3. Immutable; serialization lives in the writer module. */
public sealed interface PdfObject
        permits PdfNull, PdfBoolean, PdfNumber, PdfName, PdfString, PdfArray, PdfDictionary, PdfStream,
        PdfIndirectReference {
}
