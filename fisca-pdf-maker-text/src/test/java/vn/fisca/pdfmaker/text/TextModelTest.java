package vn.fisca.pdfmaker.text;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.font.FontFamily;
import vn.fisca.pdfmaker.font.FontFace;
import vn.fisca.pdfmaker.font.FontMetrics;
import vn.fisca.pdfmaker.font.FontRequest;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TextModelTest {

    @Test
    void shouldNormalizeScriptTag() {
        assertThat(
                new TextScript("latn").tag()
        ).isEqualTo("Latn");
    }

    @Test
    void shouldRejectInvalidScriptTag() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new TextScript("latin")
                );
    }

    @Test
    void shouldNormalizeLanguageTag() {
        assertThat(
                new LanguageTag("vi_vn").value()
        ).isEqualTo("vi-VN");
    }

    @Test
    void shouldCreateShapingRequest() {
        ShapingRequest request =
                new ShapingRequest(
                        "Xin chào",
                        resolvedFont(),
                        LayoutUnit.fromPoints(12),
                        TextDirection.LEFT_TO_RIGHT,
                        TextScript.LATIN,
                        new LanguageTag("vi")
                );

        assertThat(request.text())
                .isEqualTo("Xin chào");

        assertThat(request.fontSize())
                .isEqualTo(
                        LayoutUnit.fromPoints(12)
                );
    }

    @Test
    void shouldRejectNonPositiveFontSize() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new ShapingRequest(
                                "Text",
                                resolvedFont(),
                                LayoutUnit.ZERO,
                                TextDirection.LEFT_TO_RIGHT,
                                TextScript.LATIN,
                                new LanguageTag("en")
                        )
                );
    }

    @Test
    void shouldDefensivelyCopyGlyphList() {
        List<ShapedGlyph> glyphs =
                new ArrayList<>();

        glyphs.add(
                glyph(
                        10,
                        0,
                        1,
                        5
                )
        );

        GlyphRun run =
                new GlyphRun(
                        "A",
                        resolvedFont(),
                        LayoutUnit.fromPoints(12),
                        TextDirection.LEFT_TO_RIGHT,
                        TextScript.LATIN,
                        new LanguageTag("en"),
                        glyphs
                );

        glyphs.add(
                glyph(
                        11,
                        0,
                        1,
                        5
                )
        );

        assertThat(run.glyphs())
                .hasSize(1);
    }

    @Test
    void shouldRejectGlyphClusterOutsideSourceText() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new GlyphRun(
                                "A",
                                resolvedFont(),
                                LayoutUnit.fromPoints(12),
                                TextDirection.LEFT_TO_RIGHT,
                                TextScript.LATIN,
                                new LanguageTag("en"),
                                List.of(
                                        glyph(
                                                10,
                                                0,
                                                2,
                                                5
                                        )
                                )
                        )
                );
    }

    @Test
    void shouldCalculateTotalGlyphAdvance() {
        GlyphRun run =
                new GlyphRun(
                        "AB",
                        resolvedFont(),
                        LayoutUnit.fromPoints(12),
                        TextDirection.LEFT_TO_RIGHT,
                        TextScript.LATIN,
                        new LanguageTag("en"),
                        List.of(
                                glyph(
                                        10,
                                        0,
                                        1,
                                        5
                                ),
                                glyph(
                                        11,
                                        1,
                                        2,
                                        7
                                )
                        )
                );

        assertThat(run.totalAdvanceX())
                .isEqualTo(
                        LayoutUnit.fromPoints(12)
                );

        assertThat(run.totalAdvanceY())
                .isEqualTo(LayoutUnit.ZERO);
    }

    private static ShapedGlyph glyph(
            int glyphId,
            int clusterStart,
            int clusterEnd,
            double advancePoints
    ) {
        return new ShapedGlyph(
                glyphId,
                LayoutUnit.fromPoints(
                        advancePoints
                ),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                clusterStart,
                clusterEnd
        );
    }

    private static ResolvedFont resolvedFont() {
        FontFamily family =
                new FontFamily("Test Sans");

        FontFace face =
                new FontFace(
                        family,
                        "TestSans-Regular",
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        new FontMetrics(
                                1000,
                                800,
                                -200,
                                200
                        ),
                        new byte[]{1, 2, 3}
                );

        FontRequest request =
                new FontRequest(
                        List.of(family),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL
                );

        return ResolvedFont.exact(
                request,
                face,
                family
        );
    }
}