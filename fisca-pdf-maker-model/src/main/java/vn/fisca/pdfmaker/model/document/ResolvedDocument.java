package vn.fisca.pdfmaker.model.document;

import vn.fisca.pdfmaker.model.style.ComputedStyle;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Logical document accompanied by source-independent computed styles.
 *
 * <p>The style map uses stable structural paths rather than source DOM
 * objects, parser objects, object identity or mutable global state. A root
 * style is mandatory and provides the final inheritance fallback.</p>
 *
 * @param document imported logical document
 * @param computedStyles explicitly resolved style snapshots by node path
 */
public record ResolvedDocument(
        LogicalDocument document,
        Map<DocumentNodePath, ComputedStyle> computedStyles
) {

    /**
     * Creates an immutable resolved document.
     */
    public ResolvedDocument {
        Objects.requireNonNull(
                document,
                "document must not be null"
        );

        Objects.requireNonNull(
                computedStyles,
                "computedStyles must not be null"
        );

        TreeMap<DocumentNodePath, ComputedStyle> sorted =
                new TreeMap<>();

        for (Map.Entry<DocumentNodePath, ComputedStyle> entry
                : computedStyles.entrySet()) {
            DocumentNodePath path =
                    Objects.requireNonNull(
                            entry.getKey(),
                            "computedStyles must not contain null paths"
                    );

            ComputedStyle style =
                    Objects.requireNonNull(
                            entry.getValue(),
                            "computedStyles must not contain null styles"
                    );

            sorted.put(path, style);
        }

        if (!sorted.containsKey(
                DocumentNodePath.root()
        )) {
            throw new IllegalArgumentException(
                    "computedStyles must contain a document-root style"
            );
        }

        computedStyles =
                Collections.unmodifiableMap(
                        new LinkedHashMap<>(sorted)
                );
    }

    /**
     * Returns the explicitly assigned style at a path.
     *
     * @param path node path
     * @return explicit style, if one is assigned
     */
    public Optional<ComputedStyle> explicitStyleAt(
            DocumentNodePath path
    ) {
        Objects.requireNonNull(
                path,
                "path must not be null"
        );

        return Optional.ofNullable(
                computedStyles.get(path)
        );
    }

    /**
     * Resolves the computed style for a node.
     *
     * <p>If the path has no explicit style, the nearest styled ancestor is
     * used. The mandatory root style guarantees a result.</p>
     *
     * @param path node path
     * @return resolved computed style
     */
    public ComputedStyle styleAt(
            DocumentNodePath path
    ) {
        Objects.requireNonNull(
                path,
                "path must not be null"
        );

        DocumentNodePath current = path;

        while (true) {
            ComputedStyle style =
                    computedStyles.get(current);

            if (style != null) {
                return style;
            }

            current =
                    current.parent()
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Resolved document has no root style"
                                    )
                            );
        }
    }
}