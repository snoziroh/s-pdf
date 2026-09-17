package vn.fisca.pdfmaker.font;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class FontModelTest {

    @Test
    void shouldNormalizeFontFamilyWhitespace() {
        FontFamily family =
                new FontFamily(
                        "  Noto   Sans  "
                );

        assertThat(family.name())
                .isEqualTo("Noto Sans");

        assertThat(family.normalizedKey())
                .isEqualTo("noto sans");
    }

    @Test
    void shouldRejectBlankFontFamily() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new FontFamily("   ")
                );
    }

    @Test
    void shouldDefensivelyCopyRequestFamilies() {
        List<FontFamily> families =
                new ArrayList<>();

        families.add(
                new FontFamily("Arial")
        );

        FontRequest request =
                new FontRequest(
                        families,
                        FontWeight.NORMAL,
                        FontSlant.NORMAL
                );

        families.add(
                new FontFamily("Other")
        );

        assertThat(request.familyCandidates())
                .extracting(FontFamily::name)
                .containsExactly("Arial");
    }

    @Test
    void shouldRejectRequestWithoutFamilies() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new FontRequest(
                                List.of(),
                                FontWeight.NORMAL,
                                FontSlant.NORMAL
                        )
                );
    }

    @Test
    void shouldDefensivelyCopyFontProgramBytes() {
        byte[] source = {1, 2, 3};

        FontFace face = new FontFace(
                new FontFamily("Arial"),
                "ArialMT",
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                metrics(),
                source
        );

        source[0] = 99;

        byte[] returned = face.data();
        returned[1] = 88;

        assertThat(face.data())
                .containsExactly(1, 2, 3);
    }

    @Test
    void shouldNormalizePostScriptName() {
        FontFace face = new FontFace(
                new FontFamily("Arial"),
                "  ArialMT  ",
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                metrics(),
                new byte[]{1}
        );

        assertThat(face.postScriptName())
                .isEqualTo("ArialMT");
    }

    @Test
    void shouldRejectInvalidUnitsPerEm() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new FontMetrics(
                                0,
                                800,
                                -200,
                                200
                        )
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