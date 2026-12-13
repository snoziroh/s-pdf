package vn.fisca.pdf.extract;

import java.awt.image.BufferedImage;

/**
 * Pixels of a PDF image in sRGB, with alpha when the image has a soft mask or is a stencil mask.
 *
 * @param image the pixels (TYPE_INT_RGB, or TYPE_INT_ARGB with alpha)
 * @param jpeg  the stored JPEG data when it can be used as is (DCT only, gray or RGB, no mask or inverted decode);
 *              otherwise {@code null}
 * @param alpha whether {@code image} has an alpha channel
 */
public record DecodedImage(BufferedImage image, byte[] jpeg, boolean alpha) {
}
