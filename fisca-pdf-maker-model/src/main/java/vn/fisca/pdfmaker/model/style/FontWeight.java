package vn.fisca.pdfmaker.model.style;

/**
 * Numeric font weight.
 *
 * <p>The range {@code 1..1000} allows style importers to preserve a
 * meaningful weight without coupling the model to CSS or a specific font
 * library.</p>
 *
 * @param value numeric font weight
 */
public record FontWeight(int value) {

    public static final FontWeight THIN = new FontWeight(100);
    public static final FontWeight EXTRA_LIGHT = new FontWeight(200);
    public static final FontWeight LIGHT = new FontWeight(300);
    public static final FontWeight NORMAL = new FontWeight(400);
    public static final FontWeight MEDIUM = new FontWeight(500);
    public static final FontWeight SEMI_BOLD = new FontWeight(600);
    public static final FontWeight BOLD = new FontWeight(700);
    public static final FontWeight EXTRA_BOLD = new FontWeight(800);
    public static final FontWeight BLACK = new FontWeight(900);

    public FontWeight {
        if (value < 1 || value > 1000) {
            throw new IllegalArgumentException(
                    "Font weight must be between 1 and 1000: " + value
            );
        }
    }
}