package vn.fisca.pdfmaker.model.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Stable structural path to a node inside a logical document tree.
 *
 * <p>Each non-negative segment identifies a child position relative to its
 * parent. The empty path identifies the document root. Paths are independent
 * of source formats and parser-specific node types.</p>
 *
 * @param segments immutable zero-based child indexes
 */
public record DocumentNodePath(
        List<Integer> segments
) implements Comparable<DocumentNodePath> {

    private static final DocumentNodePath ROOT =
            new DocumentNodePath(List.of());

    /**
     * Creates and validates a document-node path.
     */
    public DocumentNodePath {
        Objects.requireNonNull(
                segments,
                "segments must not be null"
        );

        for (Integer segment : segments) {
            Objects.requireNonNull(
                    segment,
                    "segments must not contain null values"
            );

            if (segment < 0) {
                throw new IllegalArgumentException(
                        "Path segments must not be negative: "
                                + segment
                );
            }
        }

        segments = List.copyOf(segments);
    }

    /**
     * Returns the document-root path.
     *
     * @return root path
     */
    public static DocumentNodePath root() {
        return ROOT;
    }

    /**
     * Creates a path from zero-based child indexes.
     *
     * @param segments child indexes
     * @return immutable path
     */
    public static DocumentNodePath of(
            int... segments
    ) {
        Objects.requireNonNull(
                segments,
                "segments must not be null"
        );

        List<Integer> copied =
                new ArrayList<>(segments.length);

        for (int segment : segments) {
            copied.add(segment);
        }

        return copied.isEmpty()
                ? root()
                : new DocumentNodePath(copied);
    }

    /**
     * Creates a direct child path.
     *
     * @param childIndex zero-based child index
     * @return child path
     */
    public DocumentNodePath child(
            int childIndex
    ) {
        if (childIndex < 0) {
            throw new IllegalArgumentException(
                    "childIndex must not be negative: "
                            + childIndex
            );
        }

        List<Integer> childSegments =
                new ArrayList<>(
                        segments.size() + 1
                );

        childSegments.addAll(segments);
        childSegments.add(childIndex);

        return new DocumentNodePath(
                childSegments
        );
    }

    /**
     * Returns the parent path.
     *
     * @return parent, or empty for the root path
     */
    public Optional<DocumentNodePath> parent() {
        if (segments.isEmpty()) {
            return Optional.empty();
        }

        if (segments.size() == 1) {
            return Optional.of(root());
        }

        return Optional.of(
                new DocumentNodePath(
                        segments.subList(
                                0,
                                segments.size() - 1
                        )
                )
        );
    }

    /**
     * Determines whether this path identifies the document root.
     *
     * @return {@code true} for the root path
     */
    public boolean isRoot() {
        return segments.isEmpty();
    }

    /**
     * Returns the path depth.
     *
     * @return number of segments
     */
    public int depth() {
        return segments.size();
    }

    @Override
    public int compareTo(
            DocumentNodePath other
    ) {
        Objects.requireNonNull(
                other,
                "other must not be null"
        );

        int sharedLength =
                Math.min(
                        segments.size(),
                        other.segments.size()
                );

        for (int index = 0;
             index < sharedLength;
             index++) {
            int comparison =
                    Integer.compare(
                            segments.get(index),
                            other.segments.get(index)
                    );

            if (comparison != 0) {
                return comparison;
            }
        }

        return Integer.compare(
                segments.size(),
                other.segments.size()
        );
    }

    @Override
    public String toString() {
        if (segments.isEmpty()) {
            return "/";
        }

        return "/"
                + String.join(
                "/",
                segments.stream()
                        .map(String::valueOf)
                        .toList()
        );
    }
}