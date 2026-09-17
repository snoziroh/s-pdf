package vn.fisca.pdfmaker.layout.flow;

/**
 * Processed explicit line-break marker.
 */
public record InlineLineBreak()
        implements InlineLayoutItem {

    /**
     * Reusable line-break marker.
     */
    public static final InlineLineBreak INSTANCE =
            new InlineLineBreak();
}