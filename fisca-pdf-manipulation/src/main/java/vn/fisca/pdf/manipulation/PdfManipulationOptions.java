package vn.fisca.pdf.manipulation;

import java.util.Objects;

/** Policy and limits for one manipulation call. */
public record PdfManipulationOptions(PdfImportPolicy policy, PdfManipulationLimits limits) {

    public PdfManipulationOptions {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(limits, "limits");
    }

    public static PdfManipulationOptions defaults() {
        return new PdfManipulationOptions(PdfImportPolicy.defaults(), PdfManipulationLimits.defaults());
    }
}
