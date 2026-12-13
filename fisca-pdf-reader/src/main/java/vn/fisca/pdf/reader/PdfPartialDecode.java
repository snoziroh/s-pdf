package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;

import java.util.List;

/**
 * A stream decoded up to (not including) its first image codec: {@code data} is the bytes so far and
 * {@code remainingFilters} the filters still to apply, with their decode parameters. Both lists are empty when the
 * whole chain was decoded.
 */
public record PdfPartialDecode(byte[] data, List<String> remainingFilters, List<PdfDictionary> remainingParameters) {

    public PdfPartialDecode {
        remainingFilters = List.copyOf(remainingFilters);
        remainingParameters = List.copyOf(remainingParameters);
    }

    /** True when every filter was applied. */
    public boolean complete() {
        return remainingFilters.isEmpty();
    }
}
