package vn.fisca.pdfmaker.font;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicFontResolverTest {

    @Test
    void shouldResolveFirstMatchingRequestedFamily() {
        FontFace arial = face(
                "Arial",
                "ArialMT",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontFace noto = face(
                "Noto Sans",
                "NotoSans-Regular",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontResolver resolver =
                resolver(
                        List.of(arial, noto),
                        List.of(
                                new FontFamily(
                                        "Fallback"
                                )
                        )
                );

        FontRequest request =
                request(
                        List.of(
                                "Missing",
                                "Arial",
                                "Noto Sans"
                        ),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL
                );

        ResolvedFont result =
                resolver.resolve(
                                request,
                                FontResolutionMode.STRICT
                        )
                        .orElseThrow();

        assertThat(result.face())
                .isSameAs(arial);

        assertThat(result.resolutionKind())
                .isEqualTo(
                        FontResolutionKind.EXACT
                );

        assertThat(result.matchedFamily().name())
                .isEqualTo("Arial");
    }

    @Test
    void shouldNotUseConfiguredFallbackInStrictMode() {
        FontFace fallback = face(
                "Noto Sans",
                "NotoSans-Regular",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontResolver resolver =
                resolver(
                        List.of(fallback),
                        List.of(
                                new FontFamily(
                                        "Noto Sans"
                                )
                        )
                );

        assertThat(
                resolver.resolve(
                        request(
                                List.of("Missing"),
                                FontWeight.NORMAL,
                                FontSlant.NORMAL
                        ),
                        FontResolutionMode.STRICT
                )
        ).isEmpty();
    }

    @Test
    void shouldUseConfiguredFallbackOnlyInSubstituteMode() {
        FontFace fallback = face(
                "Noto Sans",
                "NotoSans-Regular",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontResolver resolver =
                resolver(
                        List.of(fallback),
                        List.of(
                                new FontFamily(
                                        "Noto Sans"
                                )
                        )
                );

        ResolvedFont result =
                resolver.resolve(
                                request(
                                        List.of("Missing"),
                                        FontWeight.NORMAL,
                                        FontSlant.NORMAL
                                ),
                                FontResolutionMode.SUBSTITUTE
                        )
                        .orElseThrow();

        assertThat(result.face())
                .isSameAs(fallback);

        assertThat(result.substituted())
                .isTrue();

        assertThat(result.matchedFamily().name())
                .isEqualTo("Noto Sans");
    }

    @Test
    void shouldNotSilentlyChangeWeight() {
        FontFace regular = face(
                "Arial",
                "ArialMT",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontResolver resolver =
                resolver(
                        List.of(regular),
                        List.of()
                );

        assertThat(
                resolver.resolve(
                        request(
                                List.of("Arial"),
                                FontWeight.BOLD,
                                FontSlant.NORMAL
                        ),
                        FontResolutionMode.STRICT
                )
        ).isEmpty();
    }

    @Test
    void shouldNotSilentlyChangeSlant() {
        FontFace regular = face(
                "Arial",
                "ArialMT",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontResolver resolver =
                resolver(
                        List.of(regular),
                        List.of()
                );

        assertThat(
                resolver.resolve(
                        request(
                                List.of("Arial"),
                                FontWeight.NORMAL,
                                FontSlant.ITALIC
                        ),
                        FontResolutionMode.STRICT
                )
        ).isEmpty();
    }

    @Test
    void shouldExcludeRequestedFamilyFromConfiguredFallbacks() {
        ConfiguredFontFallbackResolver resolver =
                new ConfiguredFontFallbackResolver(
                        List.of(
                                new FontFamily("Arial"),
                                new FontFamily("Noto Sans")
                        )
                );

        FontRequest request =
                request(
                        List.of("Arial"),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL
                );

        assertThat(
                resolver.fallbackFamilies(request)
        )
                .extracting(FontFamily::name)
                .containsExactly("Noto Sans");
    }

    private static FontResolver resolver(
            List<FontFace> faces,
            List<FontFamily> fallbacks
    ) {
        return new DeterministicFontResolver(
                new FontRegistry(faces),
                new ExactFontMatcher(),
                new ConfiguredFontFallbackResolver(
                        fallbacks
                )
        );
    }

    private static FontRequest request(
            List<String> familyNames,
            FontWeight weight,
            FontSlant slant
    ) {
        return new FontRequest(
                familyNames.stream()
                        .map(FontFamily::new)
                        .toList(),
                weight,
                slant
        );
    }

    private static FontFace face(
            String family,
            String postScriptName,
            FontWeight weight,
            FontSlant slant
    ) {
        return new FontFace(
                new FontFamily(family),
                postScriptName,
                weight,
                slant,
                new FontMetrics(
                        1000,
                        800,
                        -200,
                        200
                ),
                new byte[]{1, 2, 3}
        );
    }
}