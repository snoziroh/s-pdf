package vn.fisca.pdfmaker.font;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class FontRegistryTest {

    @Test
    void shouldFindFamilyCaseInsensitively() {
        FontFace regular = face(
                "Noto Sans",
                "NotoSans-Regular",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontRegistry registry =
                new FontRegistry(
                        List.of(regular)
                );

        assertThat(
                registry.facesFor(
                        new FontFamily("nOtO sAnS")
                )
        ).containsExactly(regular);
    }

    @Test
    void shouldPreserveRegisteredFaces() {
        FontFace regular = face(
                "Arial",
                "ArialMT",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontFace bold = face(
                "Arial",
                "Arial-BoldMT",
                FontWeight.BOLD,
                FontSlant.NORMAL
        );

        FontRegistry registry =
                new FontRegistry(
                        List.of(regular, bold)
                );

        assertThat(registry.faces())
                .containsExactly(
                        regular,
                        bold
                );
    }

    @Test
    void shouldDefensivelyCopyFaceList() {
        List<FontFace> source =
                new ArrayList<>();

        FontFace face = face(
                "Arial",
                "ArialMT",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        source.add(face);

        FontRegistry registry =
                new FontRegistry(source);

        source.clear();

        assertThat(registry.faces())
                .containsExactly(face);
    }

    @Test
    void shouldRejectDuplicatePostScriptName() {
        FontFace first = face(
                "Family A",
                "SharedName",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontFace second = face(
                "Family B",
                "sharedname",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new FontRegistry(
                                List.of(
                                        first,
                                        second
                                )
                        )
                )
                .withMessageContaining(
                        "Duplicate PostScript font name"
                );
    }

    @Test
    void shouldRejectAmbiguousFaceStyle() {
        FontFace first = face(
                "Arial",
                "Arial-Regular-A",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        FontFace second = face(
                "arial",
                "Arial-Regular-B",
                FontWeight.NORMAL,
                FontSlant.NORMAL
        );

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new FontRegistry(
                                List.of(
                                        first,
                                        second
                                )
                        )
                )
                .withMessageContaining(
                        "Ambiguous font face registration"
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