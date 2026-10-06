package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;

import java.util.LinkedHashMap;
import java.util.Map;

/** One page being built: its size, its content stream and the font/image resources the content refers to. */
public final class PdfPageBuilder {

    private final double width;
    private final double height;
    private final ContentStreamBuilder content = new ContentStreamBuilder();
    private final Map<PdfIndirectReference, PdfName> fonts = new LinkedHashMap<>();
    private final Map<PdfIndirectReference, PdfName> images = new LinkedHashMap<>();
    private final Map<PdfIndirectReference, PdfName> graphicsStates = new LinkedHashMap<>();

    PdfPageBuilder(double width, double height) {
        this.width = width;
        this.height = height;
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    public ContentStreamBuilder content() {
        return content;
    }

    /** The resource name (/F1, /F2, ...) of a font object on this page; the same font always gets the same name. */
    public PdfName useFont(PdfIndirectReference font) {
        return fonts.computeIfAbsent(font, key -> PdfName.of("F" + (fonts.size() + 1)));
    }

    /** The resource name (/Im1, /Im2, ...) of an image XObject on this page. */
    public PdfName useImage(PdfIndirectReference image) {
        return images.computeIfAbsent(image, key -> PdfName.of("Im" + (images.size() + 1)));
    }

    /** The resource name (/GS1, /GS2, ...) of an ExtGState on this page, numbered by first use. */
    public PdfName useGraphicsState(PdfIndirectReference state) {
        return graphicsStates.computeIfAbsent(state, key -> PdfName.of("GS" + (graphicsStates.size() + 1)));
    }

    Map<PdfIndirectReference, PdfName> graphicsStates() {
        return graphicsStates;
    }

    Map<PdfIndirectReference, PdfName> fonts() {
        return fonts;
    }

    Map<PdfIndirectReference, PdfName> images() {
        return images;
    }
}
