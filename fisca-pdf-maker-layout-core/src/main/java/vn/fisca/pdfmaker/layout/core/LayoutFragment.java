package vn.fisca.pdfmaker.layout.core;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.layout.DrawingCommand;
import vn.fisca.pdfmaker.model.layout.FontResource;
import vn.fisca.pdfmaker.model.layout.ImageResource;

import java.util.List;
import java.util.Objects;

/**
 * Fixed geometry, drawing commands and resources produced by one layout
 * operation.
 *
 * <p>Commands use final logical page coordinates for the area in which the
 * fragment was laid out. Painting order is preserved by the command list.
 * Resources travel with the fragment so pagination can construct a complete
 * {@code PagedDocument} without resolving fonts or images again.</p>
 *
 * @param width consumed width
 * @param height consumed height
 * @param commands ordered fixed-layout drawing commands
 * @param fontResources font resources referenced by commands
 * @param imageResources image resources referenced by commands
 */
public record LayoutFragment(
        LayoutUnit width,
        LayoutUnit height,
        List<DrawingCommand> commands,
        List<FontResource> fontResources,
        List<ImageResource> imageResources
) {

    public LayoutFragment {
        Objects.requireNonNull(
                width,
                "width must not be null"
        );

        Objects.requireNonNull(
                height,
                "height must not be null"
        );

        Objects.requireNonNull(
                commands,
                "commands must not be null"
        );

        Objects.requireNonNull(
                fontResources,
                "fontResources must not be null"
        );

        Objects.requireNonNull(
                imageResources,
                "imageResources must not be null"
        );

        if (width.isNegative()) {
            throw new IllegalArgumentException(
                    "width must not be negative"
            );
        }

        if (height.isNegative()) {
            throw new IllegalArgumentException(
                    "height must not be negative"
            );
        }

        requireNoNullValues(commands, "commands");
        requireNoNullValues(fontResources, "fontResources");
        requireNoNullValues(imageResources, "imageResources");

        commands = List.copyOf(commands);
        fontResources = List.copyOf(fontResources);
        imageResources = List.copyOf(imageResources);
    }

    /**
     * Creates a fragment without resources.
     *
     * @param width consumed width
     * @param height consumed height
     * @param commands drawing commands
     */
    public LayoutFragment(
            LayoutUnit width,
            LayoutUnit height,
            List<DrawingCommand> commands
    ) {
        this(
                width,
                height,
                commands,
                List.of(),
                List.of()
        );
    }

    /**
     * Creates an empty fragment.
     *
     * @return zero-sized fragment with no commands or resources
     */
    public static LayoutFragment empty() {
        return new LayoutFragment(
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                List.of(),
                List.of(),
                List.of()
        );
    }

    /**
     * Determines whether the fragment consumes no geometry and emits no
     * drawing commands.
     *
     * @return {@code true} for an empty fragment
     */
    public boolean isEmpty() {
        return width.isZero()
                && height.isZero()
                && commands.isEmpty();
    }

    private static void requireNoNullValues(
            List<?> values,
            String name
    ) {
        if (values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    name + " must not contain null values"
            );
        }
    }
}