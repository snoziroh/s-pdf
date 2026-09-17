package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Font matcher that requires an exact weight and slant match.
 *
 * <p>Approximate CSS/Word weight matching is intentionally deferred until
 * those rules are specified explicitly. This implementation never silently
 * changes style.</p>
 */
public final class ExactFontMatcher
        implements FontMatcher {

    @Override
    public Optional<FontFace> match(
            List<FontFace> candidates,
            FontWeight weight,
            FontSlant slant
    ) {
        Objects.requireNonNull(
                candidates,
                "candidates must not be null"
        );

        Objects.requireNonNull(
                weight,
                "weight must not be null"
        );

        Objects.requireNonNull(
                slant,
                "slant must not be null"
        );

        for (FontFace candidate : candidates) {
            Objects.requireNonNull(
                    candidate,
                    "candidates must not contain null"
            );

            if (candidate.weight().equals(weight)
                    && candidate.slant() == slant) {
                return Optional.of(candidate);
            }
        }

        return Optional.empty();
    }
}