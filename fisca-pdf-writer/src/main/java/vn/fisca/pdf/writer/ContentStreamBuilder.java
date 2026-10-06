package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfString;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Builds a page content stream, one operator per line. It knows nothing about fonts or images beyond the resource
 * names it is handed, and it checks that text objects and graphics states are balanced.
 */
public final class ContentStreamBuilder {

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private int stateDepth;
    private boolean inText;

    public ContentStreamBuilder saveState() {
        stateDepth++;
        return operator("q");
    }

    public ContentStreamBuilder restoreState() {
        if (stateDepth == 0) {
            throw new IllegalStateException("Q without a matching q");
        }
        stateDepth--;
        return operator("Q");
    }

    public ContentStreamBuilder beginText() {
        if (inText) {
            throw new IllegalStateException("Text objects cannot be nested");
        }
        inText = true;
        return operator("BT");
    }

    public ContentStreamBuilder endText() {
        requireText("ET");
        inText = false;
        return operator("ET");
    }

    public ContentStreamBuilder setFont(PdfName resource, double size) {
        requireText("Tf");
        return operator("Tf", resource, size);
    }

    public ContentStreamBuilder moveText(double x, double y) {
        requireText("Td");
        return operator("Td", x, y);
    }

    public ContentStreamBuilder setTextMatrix(double a, double b, double c, double d, double e, double f) {
        requireText("Tm");
        return operator("Tm", a, b, c, d, e, f);
    }

    public ContentStreamBuilder showText(PdfString text) {
        requireText("Tj");
        return operator("Tj", text);
    }

    public ContentStreamBuilder transform(double a, double b, double c, double d, double e, double f) {
        return operator("cm", a, b, c, d, e, f);
    }

    public ContentStreamBuilder setLineWidth(double width) {
        return operator("w", width);
    }

    public ContentStreamBuilder setStrokeRgb(double red, double green, double blue) {
        return operator("RG", red, green, blue);
    }

    public ContentStreamBuilder setFillRgb(double red, double green, double blue) {
        return operator("rg", red, green, blue);
    }

    public ContentStreamBuilder moveTo(double x, double y) {
        return operator("m", x, y);
    }

    public ContentStreamBuilder lineTo(double x, double y) {
        return operator("l", x, y);
    }

    public ContentStreamBuilder rectangle(double x, double y, double width, double height) {
        return operator("re", x, y, width, height);
    }

    public ContentStreamBuilder curveTo(double x1,double y1,double x2,double y2,double x3,double y3) {
        return operator("c",x1,y1,x2,y2,x3,y3);
    }
    public ContentStreamBuilder closePath() { return operator("h"); }
    public ContentStreamBuilder fillAndStroke() { return operator("B"); }
    public ContentStreamBuilder setCharacterSpacing(double spacing) { requireText("Tc"); return operator("Tc",spacing); }

    public ContentStreamBuilder stroke() {
        return operator("S");
    }

    public ContentStreamBuilder fill() {
        return operator("f");
    }

    /** {@code f*}: fill with the even-odd rule. */
    public ContentStreamBuilder fillEvenOdd() {
        return operator("f*");
    }

    /** {@code J}: 0 butt, 1 round, 2 projecting square. */
    public ContentStreamBuilder setLineCap(int cap) {
        if (cap < 0 || cap > 2) {
            throw new IllegalArgumentException("Line cap must be 0, 1 or 2: " + cap);
        }
        return operator("J", cap);
    }

    /** {@code j}: 0 miter, 1 round, 2 bevel. */
    public ContentStreamBuilder setLineJoin(int join) {
        if (join < 0 || join > 2) {
            throw new IllegalArgumentException("Line join must be 0, 1 or 2: " + join);
        }
        return operator("j", join);
    }

    /** {@code gs}: applies the ExtGState registered under {@code resource}. */
    public ContentStreamBuilder setGraphicsState(PdfName resource) {
        return operator("gs", resource);
    }

    /** {@code W n}: clips to the current path and ends it. */
    public ContentStreamBuilder clip() {
        operator("W");
        return operator("n");
    }

    /** {@code d}: {@code [a b ...] phase d}; an empty pattern is a solid line. */
    public ContentStreamBuilder setLineDash(double[] pattern, double phase) {
        StringBuilder text = new StringBuilder("[");
        for (int index = 0; index < pattern.length; index++) {
            if (!Double.isFinite(pattern[index]) || pattern[index] < 0) {
                throw new IllegalArgumentException("Dash lengths must be finite and >= 0");
            }
            if (index > 0) {
                text.append(' ');
            }
            text.append(PdfNumber.of(pattern[index]).toPdf());
        }
        text.append("] ").append(PdfNumber.of(phase).toPdf()).append(" d\n");
        try {
            bytes.write(text.toString().getBytes(StandardCharsets.US_ASCII));
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return this;
    }

    /** {@code Tj} with a hex string of already-encoded character codes (Type0 fonts). */
    public ContentStreamBuilder showEncoded(byte[] codes) {
        requireText("Tj");
        StringBuilder hex = new StringBuilder(codes.length * 2 + 2).append('<');
        for (byte code : codes) {
            hex.append(String.format("%02X", code & 0xFF));
        }
        try {
            bytes.write(hex.append("> Tj\n").toString().getBytes(StandardCharsets.US_ASCII));
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return this;
    }

    /** {@code Do}: paints an XObject (an image) registered under {@code resource}. */
    public ContentStreamBuilder paintXObject(PdfName resource) {
        return operator("Do", resource);
    }

    /** The finished stream. Fails if a text object or graphics state is still open. */
    public byte[] toByteArray() {
        if (inText) {
            throw new IllegalStateException("Content stream ends inside a text object (missing ET)");
        }
        if (stateDepth != 0) {
            throw new IllegalStateException("Content stream ends with " + stateDepth + " unrestored graphics state(s)");
        }
        return bytes.toByteArray();
    }

    private void requireText(String operator) {
        if (!inText) {
            throw new IllegalStateException(operator + " is only valid inside a text object (BT ... ET)");
        }
    }

    private ContentStreamBuilder operator(String operator, Object... operands) {
        try {
            for (Object operand : operands) {
                switch (operand) {
                    case Number number -> bytes.write(PdfNumber.of(number.doubleValue()).toPdf()
                            .getBytes(StandardCharsets.US_ASCII));
                    case PdfName name -> PdfObjectSerializer.write(name, bytes);
                    case PdfString string -> PdfObjectSerializer.write(string, bytes);
                    default -> throw new IllegalArgumentException("Unsupported operand " + operand);
                }
                bytes.write(' ');
            }
            bytes.write(operator.getBytes(StandardCharsets.US_ASCII));
            bytes.write('\n');
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return this;
    }
}
