package vn.fisca.pdfmaker.font;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic font resolver using an immutable registry, explicit matcher
 * and explicit fallback configuration.
 *
 * <p>Requested families are attempted first and in source order.
 * Configured fallback families are considered only in substitute mode.
 * Coverage-aware resolution skips style-compatible faces that cannot cover
 * the complete requested text range.</p>
 */
public final class DeterministicFontResolver
        implements FontResolver {

    private final FontRegistry registry;
    private final FontMatcher matcher;
    private final FontFallbackResolver fallbackResolver;

    /**
     * Creates a resolver.
     *
     * @param registry available font registry
     * @param matcher face matcher
     * @param fallbackResolver configured fallback provider
     */
    public DeterministicFontResolver(
            FontRegistry registry,
            FontMatcher matcher,
            FontFallbackResolver fallbackResolver
    ) {
        this.registry = Objects.requireNonNull(
                registry,
                "registry must not be null"
        );

        this.matcher = Objects.requireNonNull(
                matcher,
                "matcher must not be null"
        );

        this.fallbackResolver =
                Objects.requireNonNull(
                        fallbackResolver,
                        "fallbackResolver must not be null"
                );
    }

    @Override
    public Optional<ResolvedFont> resolve(
            FontRequest request,
            FontResolutionMode mode
    ) {
        return resolveInternal(
                request,
                mode,
                null
        );
    }

    @Override
    public Optional<ResolvedFont> resolve(
            FontRequest request,
            FontResolutionMode mode,
            String text
    ) {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        return resolveInternal(
                request,
                mode,
                text
        );
    }

    private Optional<ResolvedFont> resolveInternal(
            FontRequest request,
            FontResolutionMode mode,
            String requiredText
    ) {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        Objects.requireNonNull(
                mode,
                "mode must not be null"
        );

        Optional<ResolvedFont> exact =
                resolveFamilies(
                        request,
                        request.familyCandidates(),
                        FontResolutionKind.EXACT,
                        requiredText
                );

        if (exact.isPresent()) {
            return exact;
        }

        if (mode == FontResolutionMode.STRICT) {
            return Optional.empty();
        }

        return resolveFamilies(
                request,
                fallbackResolver
                        .fallbackFamilies(request),
                FontResolutionKind.SUBSTITUTED,
                requiredText
        );
    }

    private Optional<ResolvedFont> resolveFamilies(
            FontRequest request,
            List<FontFamily> families,
            FontResolutionKind kind,
            String requiredText
    ) {
        for (FontFamily family : families) {
            List<FontFace> candidates =
                    registry.facesFor(family);

            Optional<FontFace> matched =
                    matcher.match(
                            candidates,
                            request.weight(),
                            request.slant()
                    );

            if (matched.isEmpty()) {
                continue;
            }

            FontFace face =
                    matched.orElseThrow();

            if (requiredText != null
                    && !face.coverage()
                    .supportsAll(requiredText)) {
                continue;
            }

            return Optional.of(
                    switch (kind) {
                        case EXACT ->
                                ResolvedFont.exact(
                                        request,
                                        face,
                                        family
                                );

                        case SUBSTITUTED ->
                                ResolvedFont.substituted(
                                        request,
                                        face,
                                        family
                                );
                    }
            );
        }

        return Optional.empty();
    }
}