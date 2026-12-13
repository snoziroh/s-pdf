package vn.fisca.font.cff;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;
import vn.fisca.font.UnsupportedFontFormatException;

import java.util.BitSet;

/**
 * Runs a Type 2 charstring far enough to know its outline's bounding box and which global and local subroutines it
 * calls. Stem hints are counted (hintmask and cntrmask carry one bit per stem) but not interpreted. The bounding box
 * covers on-curve points and Bézier control points alike, so for curves it can be slightly larger than the ink.
 *
 * <p>The deprecated arithmetic and storage operators and the seac form of endchar are rejected as unsupported;
 * modern OpenType fonts do not use them.</p>
 */
public final class Type2CharStringScanner {

    private static final int MAX_STACK = 48;
    private static final int MAX_DEPTH = 10;
    private static final int MAX_OPERATIONS = 200_000;

    /** Outline bounds (empty when the glyph has no points) and the subroutines the glyph used. */
    public record Result(boolean empty, double xMin, double yMin, double xMax, double yMax,
                         BitSet globalSubrs, BitSet localSubrs) {
    }

    private final CffIndex globalSubrs;
    private final CffIndex localSubrs;
    private final int globalBias;
    private final int localBias;
    private final BitSet usedGlobal = new BitSet();
    private final BitSet usedLocal = new BitSet();
    private final double[] stack = new double[MAX_STACK];
    private int depth;
    private int stems;
    private boolean widthDone;
    private boolean ended;
    private int operations;
    private double x;
    private double y;
    private boolean hasPoints;
    private double xMin = Double.POSITIVE_INFINITY;
    private double yMin = Double.POSITIVE_INFINITY;
    private double xMax = Double.NEGATIVE_INFINITY;
    private double yMax = Double.NEGATIVE_INFINITY;
    private int sp;

    private Type2CharStringScanner(CffIndex globalSubrs, CffIndex localSubrs) {
        this.globalSubrs = globalSubrs;
        this.localSubrs = localSubrs;
        this.globalBias = bias(globalSubrs.count());
        this.localBias = bias(localSubrs.count());
    }

    static int bias(int count) {
        return count < 1240 ? 107 : count < 33900 ? 1131 : 32768;
    }

    static Result scan(FontDataReader charString, CffIndex globalSubrs, CffIndex localSubrs) {
        Type2CharStringScanner scanner = new Type2CharStringScanner(globalSubrs, localSubrs);
        scanner.run(charString);
        if (!scanner.hasPoints) {
            return new Result(true, 0, 0, 0, 0, scanner.usedGlobal, scanner.usedLocal);
        }
        return new Result(false, scanner.xMin, scanner.yMin, scanner.xMax, scanner.yMax,
                scanner.usedGlobal, scanner.usedLocal);
    }

    private void run(FontDataReader code) {
        if (++depth > MAX_DEPTH) {
            throw new FontFormatException("Type 2 charstring subroutines nest deeper than " + MAX_DEPTH);
        }
        while (code.remaining() > 0 && !ended) {
            if (++operations > MAX_OPERATIONS) {
                throw new FontFormatException("Type 2 charstring runs too long");
            }
            int b0 = code.u8();
            if (b0 >= 32 || b0 == 28) {
                push(readNumber(code, b0));
                continue;
            }
            switch (b0) {
                case 1, 3, 18, 23 -> { // hstem, vstem, hstemhm, vstemhm
                    width(sp % 2 == 1);
                    stems += sp / 2;
                    sp = 0;
                }
                case 19, 20 -> { // hintmask, cntrmask: an implicit vstem may precede
                    width(sp % 2 == 1);
                    stems += sp / 2;
                    sp = 0;
                    code.skip((stems + 7) / 8);
                }
                case 21 -> { // rmoveto
                    width(sp > 2);
                    x += arg(sp - 2);
                    y += arg(sp - 1);
                    point(x, y);
                    sp = 0;
                }
                case 22 -> { // hmoveto
                    width(sp > 1);
                    x += arg(sp - 1);
                    point(x, y);
                    sp = 0;
                }
                case 4 -> { // vmoveto
                    width(sp > 1);
                    y += arg(sp - 1);
                    point(x, y);
                    sp = 0;
                }
                case 5 -> { // rlineto
                    for (int i = 0; i + 1 < sp; i += 2) {
                        x += stack[i];
                        y += stack[i + 1];
                        point(x, y);
                    }
                    sp = 0;
                }
                case 6, 7 -> { // hlineto, vlineto: alternating
                    boolean horizontal = b0 == 6;
                    for (int i = 0; i < sp; i++) {
                        if (horizontal) {
                            x += stack[i];
                        } else {
                            y += stack[i];
                        }
                        point(x, y);
                        horizontal = !horizontal;
                    }
                    sp = 0;
                }
                case 8 -> { // rrcurveto
                    for (int i = 0; i + 5 < sp; i += 6) {
                        curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]);
                    }
                    sp = 0;
                }
                case 24 -> { // rcurveline
                    int i = 0;
                    for (; i + 5 < sp - 2; i += 6) {
                        curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]);
                    }
                    if (i + 1 < sp) {
                        x += stack[i];
                        y += stack[i + 1];
                        point(x, y);
                    }
                    sp = 0;
                }
                case 25 -> { // rlinecurve
                    int i = 0;
                    for (; i + 1 < sp - 6; i += 2) {
                        x += stack[i];
                        y += stack[i + 1];
                        point(x, y);
                    }
                    if (i + 5 < sp) {
                        curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]);
                    }
                    sp = 0;
                }
                case 26 -> { // vvcurveto
                    int i = 0;
                    double dx1 = 0;
                    if (sp % 2 == 1) {
                        dx1 = stack[0];
                        i = 1;
                    }
                    for (; i + 3 < sp; i += 4) {
                        curve(dx1, stack[i], stack[i + 1], stack[i + 2], 0, stack[i + 3]);
                        dx1 = 0;
                    }
                    sp = 0;
                }
                case 27 -> { // hhcurveto
                    int i = 0;
                    double dy1 = 0;
                    if (sp % 2 == 1) {
                        dy1 = stack[0];
                        i = 1;
                    }
                    for (; i + 3 < sp; i += 4) {
                        curve(stack[i], dy1, stack[i + 1], stack[i + 2], stack[i + 3], 0);
                        dy1 = 0;
                    }
                    sp = 0;
                }
                case 30, 31 -> { // vhcurveto, hvcurveto: alternating, optional last delta
                    boolean horizontal = b0 == 31;
                    int i = 0;
                    while (sp - i >= 4) {
                        double last = sp - i == 5 ? stack[i + 4] : 0;
                        if (horizontal) {
                            curve(stack[i], 0, stack[i + 1], stack[i + 2], last, stack[i + 3]);
                        } else {
                            curve(0, stack[i], stack[i + 1], stack[i + 2], stack[i + 3], last);
                        }
                        i += sp - i == 5 ? 5 : 4;
                        horizontal = !horizontal;
                    }
                    sp = 0;
                }
                case 10 -> callSubr(localSubrs, localBias, usedLocal);
                case 29 -> callSubr(globalSubrs, globalBias, usedGlobal);
                case 11 -> { // return
                    depth--;
                    return;
                }
                case 14 -> { // endchar
                    if (sp == 4 || sp == 5) {
                        throw new UnsupportedFontFormatException("Type 2 endchar as seac is not supported");
                    }
                    width(sp == 1);
                    sp = 0;
                    ended = true;
                }
                case 12 -> flexOrUnsupported(code.u8());
                default -> throw new FontFormatException("Reserved Type 2 charstring operator " + b0);
            }
        }
        depth--;
    }

    private void callSubr(CffIndex subrs, int bias, BitSet used) {
        if (sp < 1) {
            throw new FontFormatException("Type 2 subroutine call without an index");
        }
        int index = (int) stack[--sp] + bias;
        if (index < 0 || index >= subrs.count()) {
            throw new FontFormatException("Type 2 subroutine " + index + " outside 0.." + (subrs.count() - 1));
        }
        used.set(index);
        run(subrs.item(index));
    }

    private void flexOrUnsupported(int op) {
        double[] s = stack;
        switch (op) {
            case 35 -> { // flex
                need(13);
                curve(s[0], s[1], s[2], s[3], s[4], s[5]);
                curve(s[6], s[7], s[8], s[9], s[10], s[11]);
            }
            case 34 -> { // hflex
                need(7);
                double startY = y;
                curve(s[0], 0, s[1], s[2], s[3], 0);
                curve(s[4], 0, s[5], startY - y, s[6], 0);
            }
            case 36 -> { // hflex1
                need(9);
                double startY = y;
                curve(s[0], s[1], s[2], s[3], s[4], 0);
                curve(s[5], 0, s[6], s[7], s[8], startY - y - s[7]);
            }
            case 37 -> { // flex1
                need(11);
                double startX = x;
                double startY = y;
                double dx = s[0] + s[2] + s[4] + s[6] + s[8];
                double dy = s[1] + s[3] + s[5] + s[7] + s[9];
                curve(s[0], s[1], s[2], s[3], s[4], s[5]);
                if (Math.abs(dx) > Math.abs(dy)) {
                    curve(s[6], s[7], s[8], s[9], s[10], startY - (y + s[7] + s[9]));
                } else {
                    curve(s[6], s[7], s[8], s[9], startX - (x + s[6] + s[8]), s[10]);
                }
            }
            default -> throw new UnsupportedFontFormatException("Type 2 charstring operator 12 " + op
                    + " is not supported");
        }
        sp = 0;
    }

    private void need(int count) {
        if (sp < count) {
            throw new FontFormatException("Type 2 flex operator with " + sp + " of " + count + " operands");
        }
    }

    /** The first stack-clearing operator may carry the advance width as an extra first operand. */
    private void width(boolean present) {
        if (!widthDone) {
            widthDone = true;
            if (present) {
                System.arraycopy(stack, 1, stack, 0, sp - 1);
                sp--;
            }
        }
    }

    private double arg(int index) {
        if (index < 0 || index >= sp) {
            throw new FontFormatException("Type 2 charstring operator lacks operands");
        }
        return stack[index];
    }

    private void curve(double dxa, double dya, double dxb, double dyb, double dxc, double dyc) {
        x += dxa;
        y += dya;
        point(x, y);
        x += dxb;
        y += dyb;
        point(x, y);
        x += dxc;
        y += dyc;
        point(x, y);
    }

    private void point(double px, double py) {
        hasPoints = true;
        xMin = Math.min(xMin, px);
        yMin = Math.min(yMin, py);
        xMax = Math.max(xMax, px);
        yMax = Math.max(yMax, py);
    }

    private void push(double value) {
        if (sp >= MAX_STACK) {
            throw new FontFormatException("Type 2 charstring stack overflow");
        }
        stack[sp++] = value;
    }

    private static double readNumber(FontDataReader code, int b0) {
        if (b0 == 28) {
            return code.i16();
        }
        if (b0 <= 246) {
            return b0 - 139;
        }
        if (b0 <= 250) {
            return (b0 - 247) * 256 + code.u8() + 108;
        }
        if (b0 <= 254) {
            return -(b0 - 251) * 256 - code.u8() - 108;
        }
        return code.i32() / 65536.0; // 255: 16.16 fixed
    }
}
