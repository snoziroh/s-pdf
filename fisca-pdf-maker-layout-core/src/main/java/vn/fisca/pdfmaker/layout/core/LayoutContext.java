package vn.fisca.pdfmaker.layout.core;

import vn.fisca.pdfmaker.font.FontManager;
import vn.fisca.pdfmaker.text.TextEngine;

import java.util.Objects;

/**
 * Immutable set of services required by layout processing.
 *
 * <p>The context deliberately exposes source-independent font and text
 * services only. It does not expose Spring, PDFBox, POI, jsoup or
 * source-format objects.</p>
 *
 * @param fontManager deterministic font-resolution service
 * @param textEngine text shaping and measurement service
 */
public record LayoutContext(
        FontManager fontManager,
        TextEngine textEngine
) {

    public LayoutContext {
        Objects.requireNonNull(
                fontManager,
                "fontManager must not be null"
        );

        Objects.requireNonNull(
                textEngine,
                "textEngine must not be null"
        );
    }
}