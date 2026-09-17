package vn.fisca.pdfmaker.font;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable font-family name.
 *
 * @param name human-readable font family name
 */
public record FontFamily(String name) {

    public FontFamily {
        Objects.requireNonNull(
                name,
                "name must not be null"
        );

        name = name.trim()
                .replaceAll("\\s+", " ");

        if (name.isEmpty()) {
            throw new IllegalArgumentException(
                    "Font family name must not be blank"
            );
        }
    }

    /**
     * Returns a deterministic case-insensitive lookup key.
     *
     * @return normalized lookup key
     */
    public String normalizedKey() {
        return name.toLowerCase(Locale.ROOT);
    }
}