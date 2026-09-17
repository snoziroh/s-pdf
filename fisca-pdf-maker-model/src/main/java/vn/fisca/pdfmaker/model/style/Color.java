package vn.fisca.pdfmaker.model.style;

/**
 * Immutable RGBA colour value.
 *
 * <p>Each channel is represented by an integer from {@code 0} to {@code 255}.
 * This type is independent from CSS, OOXML, XSL-FO, PDFBox and any other
 * source or rendering technology.</p>
 *
 * @param red red channel
 * @param green green channel
 * @param blue blue channel
 * @param alpha alpha channel where {@code 0} is fully transparent and
 *              {@code 255} is fully opaque
 */
public record Color(
        int red,
        int green,
        int blue,
        int alpha
) {

    public static final Color BLACK = new Color(0, 0, 0, 255);
    public static final Color WHITE = new Color(255, 255, 255, 255);
    public static final Color TRANSPARENT = new Color(0, 0, 0, 0);

    public Color {
        validateChannel("red", red);
        validateChannel("green", green);
        validateChannel("blue", blue);
        validateChannel("alpha", alpha);
    }

    /**
     * Creates a fully opaque RGB colour.
     *
     * @param red red channel
     * @param green green channel
     * @param blue blue channel
     * @return colour value
     */
    public static Color rgb(int red, int green, int blue) {
        return new Color(red, green, blue, 255);
    }

    /**
     * Creates an RGBA colour.
     *
     * @param red red channel
     * @param green green channel
     * @param blue blue channel
     * @param alpha alpha channel
     * @return colour value
     */
    public static Color rgba(int red, int green, int blue, int alpha) {
        return new Color(red, green, blue, alpha);
    }

    private static void validateChannel(String name, int value) {
        if (value < 0 || value > 255) {
            throw new IllegalArgumentException(
                    name + " must be between 0 and 255: " + value
            );
        }
    }
}