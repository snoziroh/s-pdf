package vn.fisca.pdf.extract;

/**
 * A PDF transformation matrix {@code [a b c d e f]}, applied to row vectors as in ISO 32000-1 section 8.3.4:
 * {@code x' = a*x + c*y + e}, {@code y' = b*x + d*y + f}.
 */
public record Matrix(double a, double b, double c, double d, double e, double f) {

    public static final Matrix IDENTITY = new Matrix(1, 0, 0, 1, 0, 0);

    public static Matrix translation(double tx, double ty) {
        return new Matrix(1, 0, 0, 1, tx, ty);
    }

    public static Matrix scaling(double sx, double sy) {
        return new Matrix(sx, 0, 0, sy, 0, 0);
    }

    /** {@code this × other}: first this transformation, then {@code other}. */
    public Matrix multiply(Matrix o) {
        return new Matrix(
                a * o.a + b * o.c,
                a * o.b + b * o.d,
                c * o.a + d * o.c,
                c * o.b + d * o.d,
                e * o.a + f * o.c + o.e,
                e * o.b + f * o.d + o.f);
    }

    public double transformX(double x, double y) {
        return a * x + c * y + e;
    }

    public double transformY(double x, double y) {
        return b * x + d * y + f;
    }

    /** Length of the image of the unit x vector (horizontal scale, ignoring translation). */
    public double scaleX() {
        return Math.hypot(a, b);
    }

    /** Length of the image of the unit y vector (vertical scale, ignoring translation). */
    public double scaleY() {
        return Math.hypot(c, d);
    }

    /** The inverse, or {@code null} when the matrix is singular. */
    public Matrix inverse() {
        double det = a * d - b * c;
        if (Math.abs(det) < 1e-12) {
            return null;
        }
        return new Matrix(d / det, -b / det, -c / det, a / det, (c * f - d * e) / det, (b * e - a * f) / det);
    }
}
