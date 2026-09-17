package vn.fisca.pdfmaker.font;

import java.util.Objects;

/**
 * Successful deterministic font-resolution result.
 *
 * @param request original font request
 * @param face selected font face
 * @param matchedFamily family that produced the selected face
 * @param resolutionKind exact or substituted resolution
 */
public record ResolvedFont(
        FontRequest request,
        FontFace face,
        FontFamily matchedFamily,
        FontResolutionKind resolutionKind
) {

    public ResolvedFont {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        Objects.requireNonNull(
                face,
                "face must not be null"
        );

        Objects.requireNonNull(
                matchedFamily,
                "matchedFamily must not be null"
        );

        Objects.requireNonNull(
                resolutionKind,
                "resolutionKind must not be null"
        );

        if (!face.family().normalizedKey().equals(
                matchedFamily.normalizedKey()
        )) {
            throw new IllegalArgumentException(
                    "matchedFamily must match the resolved face family"
            );
        }
    }

    /**
     * Creates an exact-family resolution result.
     *
     * @param request original request
     * @param face resolved face
     * @param matchedFamily matching requested family
     * @return exact resolution
     */
    public static ResolvedFont exact(
            FontRequest request,
            FontFace face,
            FontFamily matchedFamily
    ) {
        return new ResolvedFont(
                request,
                face,
                matchedFamily,
                FontResolutionKind.EXACT
        );
    }

    /**
     * Creates an explicit configured substitution result.
     *
     * @param request original request
     * @param face fallback face
     * @param matchedFamily configured fallback family
     * @return substituted resolution
     */
    public static ResolvedFont substituted(
            FontRequest request,
            FontFace face,
            FontFamily matchedFamily
    ) {
        return new ResolvedFont(
                request,
                face,
                matchedFamily,
                FontResolutionKind.SUBSTITUTED
        );
    }

    /**
     * Determines whether this resolution used configured substitution.
     *
     * @return {@code true} for substituted resolution
     */
    public boolean substituted() {
        return resolutionKind
                == FontResolutionKind.SUBSTITUTED;
    }
}