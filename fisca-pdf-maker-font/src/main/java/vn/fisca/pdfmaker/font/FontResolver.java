package vn.fisca.pdfmaker.font;

import java.util.Objects;
import java.util.Optional;

/**
 * Resolves a font request against a deterministic set of available fonts.
 *
 * <p>An empty result means no permitted face satisfies the requested style
 * and optional Unicode coverage.</p>
 */
public interface FontResolver {

    /**
     * Attempts to resolve a request without a text-coverage constraint.
     *
     * @param request font request
     * @param mode resolution mode
     * @return exact or substituted resolution, or empty
     */
    Optional<ResolvedFont> resolve(
            FontRequest request,
            FontResolutionMode mode
    );

    /**
     * Resolves a font capable of processing all required code points.
     *
     * <p>Implementations should override this method when they can continue
     * searching after a style-compatible face lacks coverage.</p>
     *
     * @param request font request
     * @param mode resolution mode
     * @param text text that the selected face must support
     * @return compatible resolution, or empty
     */
    default Optional<ResolvedFont> resolve(
            FontRequest request,
            FontResolutionMode mode,
            String text
    ) {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        return resolve(request, mode)
                .filter(resolvedFont ->
                        resolvedFont.face()
                                .coverage()
                                .supportsAll(text)
                );
    }
}