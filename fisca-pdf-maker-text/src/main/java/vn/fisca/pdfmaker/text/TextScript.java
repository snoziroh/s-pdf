package vn.fisca.pdfmaker.text;

import java.util.Locale;
import java.util.Objects;

/**
 * ISO 15924 script code used during text shaping.
 *
 * <p>Examples include {@code Latn}, {@code Arab}, {@code Cyrl} and
 * {@code Hani}.</p>
 *
 * @param tag four-letter ISO 15924 script tag
 */
public record TextScript(String tag) {

    public static final TextScript LATIN =
            new TextScript("Latn");

    public static final TextScript COMMON =
            new TextScript("Zyyy");

    public static final TextScript INHERITED =
            new TextScript("Zinh");

    public static final TextScript UNKNOWN =
            new TextScript("Zzzz");

    public TextScript {
        Objects.requireNonNull(
                tag,
                "tag must not be null"
        );

        String normalized = tag.trim();

        if (!normalized.matches("[A-Za-z]{4}")) {
            throw new IllegalArgumentException(
                    "Script tag must contain exactly four ASCII letters: "
                            + tag
            );
        }

        tag = normalized
                .substring(0, 1)
                .toUpperCase(Locale.ROOT)
                + normalized
                .substring(1)
                .toLowerCase(Locale.ROOT);
    }
}