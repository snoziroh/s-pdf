package vn.fisca.pdf.backend;

/** Affine transform in PDF page space: x'=a*x+c*y+e, y'=b*x+d*y+f. */
public record TransformMatrix(double a, double b, double c, double d, double e, double f) {
    public TransformMatrix {
        for (double value : new double[]{a,b,c,d,e,f})
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
    }
    public static TransformMatrix identity() { return scale(1, 1); }
    public static TransformMatrix translation(double x, double y) { return new TransformMatrix(1,0,0,1,x,y); }
    public static TransformMatrix scale(double x, double y) { return new TransformMatrix(x,0,0,y,0,0); }
    public static TransformMatrix rotation(double radians) {
        double c=Math.cos(radians), s=Math.sin(radians);
        return new TransformMatrix(c,s,-s,c,0,0);
    }
    /** this * other: applies other first, then this. */
    public TransformMatrix multiply(TransformMatrix o) {
        return new TransformMatrix(a*o.a+c*o.b, b*o.a+d*o.b,
                a*o.c+c*o.d, b*o.c+d*o.d, a*o.e+c*o.f+e, b*o.e+d*o.f+f);
    }
}
