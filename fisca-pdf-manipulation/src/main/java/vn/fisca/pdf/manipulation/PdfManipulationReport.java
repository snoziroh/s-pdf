package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.reader.PdfVersion;

import java.util.List;

/** What a manipulation wrote: page count, the header version, and every feature that was cleared or dropped. */
public record PdfManipulationReport(int pageCount, PdfVersion version, List<String> warnings) {

    public PdfManipulationReport {
        warnings = List.copyOf(warnings);
    }
}
