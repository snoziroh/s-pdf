package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.List;
import java.util.Objects;

/**
 * One fixed-layout page.
 *
 * <p>The coordinate system uses the project-wide logical convention:
 * origin at the top-left, positive x to the right and positive y downward.
 * Commands are painted in list order.</p>
 *
 * @param width physical page width
 * @param height physical page height
 * @param commands ordered drawing commands
 */
public record FixedPage(
        LayoutUnit width,
        LayoutUnit height,
        List<DrawingCommand> commands
) {

    public FixedPage {
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(height, "height must not be null");
        Objects.requireNonNull(commands, "commands must not be null");

        if (!width.isPositive()) {
            throw new IllegalArgumentException(
                    "Page width must be greater than zero"
            );
        }

        if (!height.isPositive()) {
            throw new IllegalArgumentException(
                    "Page height must be greater than zero"
            );
        }

        commands = List.copyOf(commands);
    }
}