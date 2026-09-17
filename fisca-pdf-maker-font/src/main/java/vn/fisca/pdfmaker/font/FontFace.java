package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.Objects;

/**
 * Immutable resolved font-face metadata together with the original font
 * program bytes and Unicode coverage.
 *
 * <p>This type does not expose PDFBox, FontBox, AWT, FreeType, HarfBuzz or
 * another implementation-specific font object.</p>
 */
public final class FontFace {

    private final FontFamily family;
    private final String postScriptName;
    private final FontWeight weight;
    private final FontSlant slant;
    private final FontMetrics metrics;
    private final FontCoverage coverage;
    private final byte[] data;

    /**
     * Creates a font face with explicit Unicode coverage.
     *
     * @param family font family
     * @param postScriptName PostScript face name
     * @param weight font weight
     * @param slant font slant
     * @param metrics intrinsic font metrics
     * @param coverage Unicode cmap coverage
     * @param data original font-program bytes
     */
    public FontFace(
            FontFamily family,
            String postScriptName,
            FontWeight weight,
            FontSlant slant,
            FontMetrics metrics,
            FontCoverage coverage,
            byte[] data
    ) {
        this.family = Objects.requireNonNull(
                family,
                "family must not be null"
        );

        Objects.requireNonNull(
                postScriptName,
                "postScriptName must not be null"
        );

        String normalizedPostScriptName =
                postScriptName.trim();

        if (normalizedPostScriptName.isEmpty()) {
            throw new IllegalArgumentException(
                    "postScriptName must not be blank"
            );
        }

        this.postScriptName =
                normalizedPostScriptName;

        this.weight = Objects.requireNonNull(
                weight,
                "weight must not be null"
        );

        this.slant = Objects.requireNonNull(
                slant,
                "slant must not be null"
        );

        this.metrics = Objects.requireNonNull(
                metrics,
                "metrics must not be null"
        );

        this.coverage = Objects.requireNonNull(
                coverage,
                "coverage must not be null"
        );

        Objects.requireNonNull(
                data,
                "data must not be null"
        );

        if (data.length == 0) {
            throw new IllegalArgumentException(
                    "Font data must not be empty"
            );
        }

        this.data = data.clone();
    }

    /**
     * Creates a synthetic or externally validated font face.
     *
     * <p>This compatibility constructor assigns unrestricted coverage. New
     * production font loaders should use the constructor accepting
     * {@link FontCoverage}.</p>
     *
     * @param family font family
     * @param postScriptName PostScript face name
     * @param weight font weight
     * @param slant font slant
     * @param metrics intrinsic font metrics
     * @param data original font-program bytes
     */
    public FontFace(
            FontFamily family,
            String postScriptName,
            FontWeight weight,
            FontSlant slant,
            FontMetrics metrics,
            byte[] data
    ) {
        this(
                family,
                postScriptName,
                weight,
                slant,
                metrics,
                FontCoverage.unrestricted(),
                data
        );
    }

    /**
     * Returns the font family.
     *
     * @return font family
     */
    public FontFamily family() {
        return family;
    }

    /**
     * Returns the PostScript face name.
     *
     * @return PostScript name
     */
    public String postScriptName() {
        return postScriptName;
    }

    /**
     * Returns the face weight.
     *
     * @return font weight
     */
    public FontWeight weight() {
        return weight;
    }

    /**
     * Returns the face slant.
     *
     * @return font slant
     */
    public FontSlant slant() {
        return slant;
    }

    /**
     * Returns intrinsic font metrics.
     *
     * @return font metrics
     */
    public FontMetrics metrics() {
        return metrics;
    }

    /**
     * Returns immutable Unicode cmap coverage.
     *
     * @return Unicode coverage
     */
    public FontCoverage coverage() {
        return coverage;
    }

    /**
     * Returns a defensive copy of the original font-program bytes.
     *
     * @return copied font data
     */
    public byte[] data() {
        return data.clone();
    }

    @Override
    public String toString() {
        return "FontFace[" + postScriptName + "]";
    }
}