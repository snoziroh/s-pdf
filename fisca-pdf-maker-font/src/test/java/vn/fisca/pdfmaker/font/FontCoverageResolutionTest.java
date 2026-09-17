package vn.fisca.pdfmaker.font;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.exception.FontNotFoundException;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class FontCoverageResolutionTest {

    @Test
    void checksExplicitUnicodeCoverage() {
        FontCoverage coverage =
                FontCoverage.of(
                        List.of(
                                (int) 'A',
                                (int) 'B',
                                0x1F600
                        )
                );

        assertThat(coverage.supports('A'))
                .isTrue();

        assertThat(coverage.supports(0x1F600))
                .isTrue();

        assertThat(coverage.supports('C'))
                .isFalse();

        assertThat(coverage.supportsAll("AB😀"))
                .isTrue();

        assertThat(coverage.supportsAll("ABC"))
                .isFalse();
    }

    @Test
    void ignoresNonRenderingUnicodeControls() {
        FontCoverage coverage =
                FontCoverage.of(
                        List.of((int) 'A')
                );

        assertThat(
                coverage.supportsAll(
                        "A\u200D\uFE0F\n"
                )
        ).isTrue();
    }

    @Test
    void usesConfiguredFallbackForCoverage() {
        FontFace latin =
                face(
                        "Primary",
                        "Primary-Regular",
                        FontCoverage.of(
                                List.of(
                                        (int) 'a',
                                        (int) 'b',
                                        (int) 'c'
                                )
                        )
                );

        FontFace arabic =
                face(
                        "Arabic Fallback",
                        "ArabicFallback-Regular",
                        FontCoverage.of(
                                List.of(
                                        0x0627,
                                        0x0628
                                )
                        )
                );

        DeterministicFontResolver resolver =
                resolver(latin, arabic);

        FontRequest request =
                request();

        ResolvedFont resolved =
                resolver.resolve(
                                request,
                                FontResolutionMode.SUBSTITUTE,
                                "اب"
                        )
                        .orElseThrow();

        assertThat(resolved.face())
                .isSameAs(arabic);

        assertThat(resolved.substituted())
                .isTrue();
    }

    @Test
    void strictModeDoesNotUseCoverageFallback() {
        DeterministicFontResolver resolver =
                resolver(
                        face(
                                "Primary",
                                "Primary-Regular",
                                FontCoverage.of(
                                        List.of((int) 'a')
                                )
                        ),
                        face(
                                "Arabic Fallback",
                                "ArabicFallback-Regular",
                                FontCoverage.of(
                                        List.of(0x0627)
                                )
                        )
                );

        assertThat(
                resolver.resolve(
                        request(),
                        FontResolutionMode.STRICT,
                        "ا"
                )
        ).isEmpty();
    }

    @Test
    void defaultManagerReportsCoverageFailure() {
        DeterministicFontResolver resolver =
                resolver(
                        face(
                                "Primary",
                                "Primary-Regular",
                                FontCoverage.of(
                                        List.of((int) 'a')
                                )
                        ),
                        face(
                                "Arabic Fallback",
                                "ArabicFallback-Regular",
                                FontCoverage.of(
                                        List.of(0x0627)
                                )
                        )
                );

        FontManager manager =
                new DefaultFontManager(
                        resolver,
                        FontResolutionMode.STRICT
                );

        assertThatExceptionOfType(
                FontNotFoundException.class
        ).isThrownBy(() ->
                manager.resolve(
                        request(),
                        "ا"
                )
        ).withMessageContaining(
                "coverage"
        );
    }

    @Test
    void legacyFaceConstructorRemainsCompatible() {
        FontFace face =
                new FontFace(
                        new FontFamily("Synthetic"),
                        "Synthetic-Regular",
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        metrics(),
                        new byte[]{1}
                );

        assertThat(face.coverage()
                .isUnrestricted())
                .isTrue();

        assertThat(face.coverage()
                .supportsAll("Latin العربية 😀"))
                .isTrue();
    }

    @Test
    void rejectsInvalidFontData() {
        OpenTypeFontLoader loader =
                new OpenTypeFontLoader();

        assertThatExceptionOfType(
                vn.fisca.pdfmaker.api.exception
                        .FontException.class
        ).isThrownBy(() ->
                loader.load(
                        new byte[]{1, 2, 3, 4},
                        "invalid-font.ttf"
                )
        ).withMessageContaining(
                "invalid-font.ttf"
        );
    }

    private static DeterministicFontResolver resolver(
            FontFace primary,
            FontFace fallback
    ) {
        return new DeterministicFontResolver(
                new FontRegistry(
                        List.of(
                                primary,
                                fallback
                        )
                ),
                new ExactFontMatcher(),
                new ConfiguredFontFallbackResolver(
                        List.of(
                                fallback.family()
                        )
                )
        );
    }

    private static FontRequest request() {
        return new FontRequest(
                List.of(
                        new FontFamily("Primary")
                ),
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );
    }

    private static FontFace face(
            String family,
            String postScriptName,
            FontCoverage coverage
    ) {
        return new FontFace(
                new FontFamily(family),
                postScriptName,
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                metrics(),
                coverage,
                new byte[]{1, 2, 3}
        );
    }

    private static FontMetrics metrics() {
        return new FontMetrics(
                1000,
                800,
                -200,
                200
        );
    }
}