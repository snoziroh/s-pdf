package vn.fisca.pdfmaker.model.document;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.document.inline.ImageInlineNode;
import vn.fisca.pdfmaker.model.geometry.LayoutSize;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageDataTest {

    @Test
    void imageDataShouldDefensivelyCopyContent() {
        byte[] source = {1, 2, 3};

        ImageData image =
                new ImageData(
                        source,
                        "image/png",
                        " Logo "
                );

        source[0] = 99;

        assertThat(image.content())
                .containsExactly(
                        (byte) 1,
                        (byte) 2,
                        (byte) 3
                );

        byte[] returned = image.content();
        returned[1] = 88;

        assertThat(image.content())
                .containsExactly(
                        (byte) 1,
                        (byte) 2,
                        (byte) 3
                );

        assertThat(image.contentSize())
                .isEqualTo(3);

        assertThat(image.altText())
                .contains("Logo");
    }

    @Test
    void imageDataShouldRejectNonImageMediaType() {
        assertThatThrownBy(
                () -> new ImageData(
                        new byte[]{1},
                        "application/pdf",
                        null
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "mediaType must be an image media type"
                );
    }

    @Test
    void imageDataShouldHaveValueEquality() {
        ImageData first =
                new ImageData(
                        new byte[]{1, 2, 3},
                        "image/png",
                        "Logo"
                );

        ImageData second =
                new ImageData(
                        new byte[]{1, 2, 3},
                        "image/png",
                        "Logo"
                );

        assertThat(first)
                .isEqualTo(second);

        assertThat(first.hashCode())
                .isEqualTo(second.hashCode());
    }

    @Test
    void inlineImageShouldRequirePositiveDimensions() {
        ImageData image =
                new ImageData(
                        new byte[]{1},
                        "image/png",
                        null
                );

        LayoutSize validSize =
                new LayoutSize(
                        LayoutUnit.fromPoints(10),
                        LayoutUnit.fromPoints(20)
                );

        ImageInlineNode valid =
                new ImageInlineNode(
                        image,
                        validSize
                );

        assertThat(valid.size())
                .isEqualTo(validSize);

        LayoutSize zeroWidth =
                new LayoutSize(
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(20)
                );

        assertThatThrownBy(
                () -> new ImageInlineNode(
                        image,
                        zeroWidth
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "image width must be greater than zero"
                );
    }
}