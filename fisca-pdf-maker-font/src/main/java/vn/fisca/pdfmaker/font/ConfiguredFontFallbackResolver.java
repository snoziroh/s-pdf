package vn.fisca.pdfmaker.font;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable fallback resolver backed by an explicitly configured ordered
 * font-family list.
 */
public final class ConfiguredFontFallbackResolver
        implements FontFallbackResolver {

    private final List<FontFamily> configuredFallbacks;

    /**
     * Creates a configured fallback resolver.
     *
     * @param configuredFallbacks fallback families in priority order
     */
    public ConfiguredFontFallbackResolver(
            List<FontFamily> configuredFallbacks
    ) {
        Objects.requireNonNull(
                configuredFallbacks,
                "configuredFallbacks must not be null"
        );

        List<FontFamily> copied =
                new ArrayList<>(
                        configuredFallbacks.size()
                );

        Set<String> seen =
                new HashSet<>();

        for (FontFamily family :
                configuredFallbacks) {

            Objects.requireNonNull(
                    family,
                    "configuredFallbacks must not contain null"
            );

            if (!seen.add(
                    family.normalizedKey()
            )) {
                throw new IllegalArgumentException(
                        "Duplicate configured fallback family: "
                                + family.name()
                );
            }

            copied.add(family);
        }

        this.configuredFallbacks =
                List.copyOf(copied);
    }

    @Override
    public List<FontFamily> fallbackFamilies(
            FontRequest request
    ) {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        Set<String> requestedKeys =
                new HashSet<>();

        for (FontFamily family :
                request.familyCandidates()) {
            requestedKeys.add(
                    family.normalizedKey()
            );
        }

        return configuredFallbacks.stream()
                .filter(family ->
                        !requestedKeys.contains(
                                family.normalizedKey()
                        )
                )
                .toList();
    }
}