package vn.fisca.pdfmaker.text;

import java.util.Locale;
import java.util.Objects;

/**
 * Normalized BCP 47 language tag used as a text-shaping hint.
 *
 * @param value normalized language tag
 */
public record LanguageTag(String value) {

    public static final LanguageTag UNDETERMINED =
            new LanguageTag("und");

    public LanguageTag {
        Objects.requireNonNull(
                value,
                "value must not be null"
        );

        String candidate =
                value.trim()
                        .replace('_', '-');

        if (candidate.isEmpty()) {
            throw new IllegalArgumentException(
                    "Language tag must not be blank"
            );
        }

        if ("und".equalsIgnoreCase(candidate)) {
            value = "und";
        } else {
            Locale locale =
                    Locale.forLanguageTag(candidate);

            if (locale.getLanguage().isEmpty()) {
                throw new IllegalArgumentException(
                        "Invalid language tag: "
                                + candidate
                );
            }

            value = locale.toLanguageTag();
        }
    }
}