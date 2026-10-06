package vn.fisca.pdf.backend;

/**
 * PDF content-stream drawing operations in page space (points, origin bottom-left). Methods map one to one onto
 * content-stream operators so both backends produce equivalent output.
 */
public interface PdfCanvas {

    /** {@code q} */
    void saveState();

    /** {@code Q} */
    void restoreState();

    /** {@code BT} */
    void beginText();

    /** {@code ET} */
    void endText();

    /** {@code Tf}; only valid inside a text object. */
    void setFont(PdfFont font, double size);

    /** {@code Td}; only valid inside a text object. */
    void moveText(double x, double y);

    /** {@code Tm}; only valid inside a text object. */
    void setTextMatrix(double a, double b, double c, double d, double e, double f);

    /** {@code Tj}; only valid inside a text object. Text the font cannot encode is rejected, never dropped. */
    void showText(String text);

    /** {@code cm}: concatenates the matrix to the current transformation matrix. */
    void transform(double a, double b, double c, double d, double e, double f);

    /** Paints the image into the given box, which is its lower-left corner and size in the current space. */
    void drawImage(PdfImage image, double x, double y, double width, double height);

    /** {@code w} */
    void setLineWidth(double width);

    /** {@code RG}; components 0..1. */
    void setStrokeColor(double red, double green, double blue);

    /** {@code rg}; components 0..1. */
    void setFillColor(double red, double green, double blue);

    /** {@code m} */
    void moveTo(double x, double y);

    /** {@code l} */
    void lineTo(double x, double y);

    /** {@code re} */
    void rectangle(double x, double y, double width, double height);

    void curveTo(double x1, double y1, double x2, double y2, double x3, double y3);
    void closePath();
    void fillAndStroke();
    /** Character spacing in points; valid inside a text object. */
    void setCharacterSpacing(double spacing);
    default void transform(TransformMatrix m) { transform(m.a(),m.b(),m.c(),m.d(),m.e(),m.f()); }
    default void setFillColor(PdfColor c) { setFillColor(c.red(),c.green(),c.blue()); }
    default void setStrokeColor(PdfColor c) { setStrokeColor(c.red(),c.green(),c.blue()); }

    /** {@code S} */
    void stroke();

    /** {@code f} */
    void fill();

    /**
     * {@code W n}: intersects the clipping path with the path built so far and ends that path without painting.
     * The clip lasts until the enclosing {@link #restoreState}.
     */
    void clip();

    /**
     * {@code d}: dash pattern in user-space units; an empty array means a solid line. The pattern and phase are
     * part of the graphics state.
     */
    void setLineDash(double[] pattern, double phase);

    /** {@code f*}: fills the current path with the even-odd rule. */
    void fillEvenOdd();

    /** {@code J}: 0 butt, 1 round, 2 projecting square. Part of the graphics state. */
    void setLineCap(int cap);

    /** {@code j}: 0 miter, 1 round, 2 bevel. Part of the graphics state. */
    void setLineJoin(int join);

    /**
     * Constant alpha of fill operations (ExtGState {@code /ca}), 0 (transparent) to 1 (opaque). Part of the graphics
     * state, so it ends at the enclosing {@link #restoreState}. Values outside [0,1] or not finite are rejected.
     */
    void setFillAlpha(double alpha);

    /** Constant alpha of stroke operations (ExtGState {@code /CA}); same rules as {@link #setFillAlpha}. */
    void setStrokeAlpha(double alpha);

    /**
     * Paints the image into the unit square of the space {@code matrix} maps to the current space: {@code q cm Do Q}.
     * A negative {@code d} draws the image upright in a space whose y axis points down.
     */
    default void drawImage(PdfImage image, TransformMatrix matrix) {
        saveState();
        transform(matrix);
        drawImage(image, 0, 0, 1, 1);
        restoreState();
    }
}
