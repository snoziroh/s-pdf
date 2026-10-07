package vn.fisca.pdf.manipulation;

import java.util.Objects;

/**
 * The one place that states what happens to document-level features when pages are copied without their document.
 * Everything not configurable here has a fixed, documented behaviour:
 *
 * <ul>
 *   <li><b>Annotations</b> are imported with their whole graph (appearance streams, actions); {@code /P} is remapped
 *       to the destination page. URI links are preserved.</li>
 *   <li><b>Internal links</b> ({@code /Dest}, GoTo {@code /D} arrays) are remapped when the target page is in the
 *       output (first copy of it) and cleared otherwise. Links by <i>named</i> destination are cleared with a
 *       warning, because the name tree is not imported.</li>
 *   <li><b>Outlines / bookmarks</b>, <b>named destinations</b> and the catalog name trees are not imported.</li>
 *   <li><b>Tagging</b>: {@code /StructTreeRoot} is not imported; {@code /StructParents} and {@code /StructParent}
 *       are removed so no stale parent-tree index survives. The output is untagged.</li>
 *   <li><b>Metadata</b>: the output {@code /Info} is the first source's (Title, Author, Subject, Keywords, Creator,
 *       CreationDate); the Producer is Fisca's; the source {@code /ID} and XMP stream are not copied.</li>
 * </ul>
 *
 * @param forms           pages with widget annotations (AcroForm fields need the document-level form dictionary)
 * @param optionalContent pages that use optional content (layers), whose definitions live in the catalog
 */
public record PdfImportPolicy(FormPolicy forms, OptionalContentPolicy optionalContent) {

    public enum FormPolicy {
        /** Fail with UnsupportedPdfFeatureException rather than silently lose form behaviour. */
        REJECT,
        /** Drop the widget annotations (their on-page appearance goes with them) and record a warning. */
        DROP_WIDGETS
    }

    public enum OptionalContentPolicy {
        /** Fail with UnsupportedPdfFeatureException. */
        REJECT,
        /** Copy the layer objects; without catalog /OCProperties viewers show everything. A warning is recorded. */
        KEEP_VISIBLE
    }

    public PdfImportPolicy {
        Objects.requireNonNull(forms, "forms");
        Objects.requireNonNull(optionalContent, "optionalContent");
    }

    public static PdfImportPolicy defaults() {
        return new PdfImportPolicy(FormPolicy.REJECT, OptionalContentPolicy.REJECT);
    }
}
