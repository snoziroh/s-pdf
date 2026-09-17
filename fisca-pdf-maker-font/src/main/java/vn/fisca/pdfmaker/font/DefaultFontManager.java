package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.api.exception.FontException;
import vn.fisca.pdfmaker.api.exception.FontNotFoundException;

import java.util.Objects;

/**
 * Default high-level font manager backed by a {@link FontResolver}.
 */
public final class DefaultFontManager
        implements FontManager {

    private final FontResolver resolver;
    private final FontResolutionMode resolutionMode;

    /**
     * Creates a font manager.
     *
     * @param resolver deterministic font resolver
     * @param resolutionMode strict or configured-substitution policy
     */
    public DefaultFontManager(
            FontResolver resolver,
            FontResolutionMode resolutionMode
    ) {
        this.resolver = Objects.requireNonNull(
                resolver,
                "resolver must not be null"
        );

        this.resolutionMode =
                Objects.requireNonNull(
                        resolutionMode,
                        "resolutionMode must not be null"
                );
    }

    @Override
    public ResolvedFont resolve(
            FontRequest request
    ) throws FontException {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        return resolver.resolve(
                        request,
                        resolutionMode
                )
                .orElseThrow(() ->
                        unresolved(request, null)
                );
    }

    @Override
    public ResolvedFont resolve(
            FontRequest request,
            String text
    ) throws FontException {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        return resolver.resolve(
                        request,
                        resolutionMode,
                        text
                )
                .orElseThrow(() ->
                        unresolved(request, text)
                );
    }

    @Override
    public FontResolutionMode resolutionMode() {
        return resolutionMode;
    }

    private static FontNotFoundException unresolved(
            FontRequest request,
            String text
    ) {
        String families =
                request.familyCandidates()
                        .stream()
                        .map(FontFamily::name)
                        .reduce(
                                (first, second) ->
                                        first + ", " + second
                        )
                        .orElse("");

        String coverageDescription =
                text == null
                        ? ""
                        : " with coverage for "
                        + text.codePointCount(
                        0,
                        text.length()
                )
                        + " code points";

        return new FontNotFoundException(
                "Unable to resolve font families ["
                        + families
                        + "] at weight "
                        + request.weight().value()
                        + " and slant "
                        + request.slant()
                        + coverageDescription
        );
    }
}