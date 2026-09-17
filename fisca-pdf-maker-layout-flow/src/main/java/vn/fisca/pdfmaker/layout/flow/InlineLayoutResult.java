package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.text.TextDirection;

import java.util.List;
import java.util.Objects;

/**
 * Ordered logical inline content prepared for line breaking.
 *
 * @param items processed text runs and explicit line breaks
 * @param baseDirection resolved paragraph base direction
 */
public record InlineLayoutResult(
        List<InlineLayoutItem> items,
        TextDirection baseDirection
) {

    public InlineLayoutResult {
        Objects.requireNonNull(
                items,
                "items must not be null"
        );

        Objects.requireNonNull(
                baseDirection,
                "baseDirection must not be null"
        );

        if (items.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "items must not contain null values"
            );
        }

        items = List.copyOf(items);
    }

    /**
     * Compatibility constructor using LTR base direction.
     *
     * @param items processed inline items
     */
    public InlineLayoutResult(
            List<InlineLayoutItem> items
    ) {
        this(
                items,
                TextDirection.LEFT_TO_RIGHT
        );
    }

    /**
     * Returns all text runs in logical source order.
     *
     * @return immutable text-run list
     */
    public List<InlineTextRun> textRuns() {
        return items.stream()
                .filter(InlineTextRun.class::isInstance)
                .map(InlineTextRun.class::cast)
                .toList();
    }

    /**
     * Determines whether no inline content remains.
     *
     * @return {@code true} when empty
     */
    public boolean isEmpty() {
        return items.isEmpty();
    }
}