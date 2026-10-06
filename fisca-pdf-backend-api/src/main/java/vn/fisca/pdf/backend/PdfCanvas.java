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

    /** {@code S} */
    void stroke();

    /** {@code f} */
    void fill();
}
