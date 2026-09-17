package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.List;
import java.util.Objects;

/**
 * Immutable request for a particular font style.
 *
 * <p>Family candidates remain ordered. Earlier entries have higher
 * resolution priority.</p>
 *
 * @param familyCandidates ordered requested font families
 * @param weight requested font weight
 * @param slant requested font slant
 */
public record FontRequest(
        List<FontFamily> familyCandidates,
        FontWeight weight,
        FontSlant slant
) {

    public FontRequest {
        Objects.requireNonNull(
                familyCandidates,
                "familyCandidates must not be null"
        );

        Objects.requireNonNull(
                weight,
                "weight must not be null"
        );

        Objects.requireNonNull(
                slant,
                "slant must not be null"
        );

        if (familyCandidates.isEmpty()) {
            throw new IllegalArgumentException(
                    "familyCandidates must not be empty"
            );
        }

        for (FontFamily family : familyCandidates) {
            Objects.requireNonNull(
                    family,
                    "familyCandidates must not contain null"
            );
        }

        familyCandidates =
                List.copyOf(familyCandidates);
    }
}