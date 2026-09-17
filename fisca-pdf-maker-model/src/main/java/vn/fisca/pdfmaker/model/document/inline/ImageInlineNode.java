package vn.fisca.pdfmaker.model.document.inline;

import vn.fisca.pdfmaker.model.document.ImageData;
import vn.fisca.pdfmaker.model.geometry.LayoutSize;

import java.util.Objects;

/**
 * Inline embedded image participating in text flow.
 *
 * @param image immutable image data
 * @param size logical display size
 */
public record ImageInlineNode(
        ImageData image,
        LayoutSize size
) implements InlineNode {

    /**
     * Creates an inline image.
     */
    public ImageInlineNode {
        Objects.requireNonNull(
                image,
                "image must not be null"
        );

        Objects.requireNonNull(
                size,
                "size must not be null"
        );

        if (!size.width().isPositive()) {
            throw new IllegalArgumentException(
                    "image width must be greater than zero"
            );
        }

        if (!size.height().isPositive()) {
            throw new IllegalArgumentException(
                    "image height must be greater than zero"
            );
        }
    }
}