package vn.fisca.pdfmaker.model.style;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Computed font properties for textual content.
 *
 * <p>The font family list is ordered. Earlier entries are preferred and
 * later entries are fallback candidates. Actual font file resolution is
 * intentionally delegated to the future font engine.</p>
 *
 * @param fontFamilies ordered font family and fallback candidates
 * @param fontSize computed font size
 * @param weight numeric font weight
 * @param slant font slant
 * @param decorations active text decorations
 * @param color text colour
 */
public record FontStyle(
        List<String> fontFamilies,
        LayoutUnit fontSize,
        FontWeight weight,
        FontSlant slant,
        Set<TextDecoration> decorations,
        Color color
) {

    public FontStyle {
        Objects.requireNonNull(fontFamilies, "fontFamilies must not be null");
        Objects.requireNonNull(fontSize, "fontSize must not be null");
        Objects.requireNonNull(weight, "weight must not be null");
        Objects.requireNonNull(slant, "slant must not be null");
        Objects.requireNonNull(decorations, "decorations must not be null");
        Objects.requireNonNull(color, "color must not be null");

        if (fontFamilies.isEmpty()) {
            throw new IllegalArgumentException(
                    "fontFamilies must contain at least one candidate"
            );
        }

        fontFamilies = fontFamilies.stream()
                .map(FontStyle::normalizeFamilyName)
                .toList();

        decorations = Set.copyOf(decorations);
    }

    private static String normalizeFamilyName(String familyName) {
        Objects.requireNonNull(
                familyName,
                "fontFamilies must not contain null entries"
        );

        String normalized = familyName.trim();

        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(
                    "fontFamilies must not contain blank entries"
            );
        }

        return normalized;
    }
}