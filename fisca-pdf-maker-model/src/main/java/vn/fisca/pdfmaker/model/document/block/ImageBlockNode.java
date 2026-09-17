package vn.fisca.pdfmaker.model.document.block;

import vn.fisca.pdfmaker.model.document.ImageData;
import vn.fisca.pdfmaker.model.geometry.LayoutSize;

import java.util.Objects;

/**
 * Block-level embedded image.
 *
 * @param image immutable image data
 * @param size logical display size
 */
public record ImageBlockNode(
        ImageData image,
        LayoutSize size
) implements BlockNode {

    /**
     * Creates an image block.
     */
    public ImageBlockNode {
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