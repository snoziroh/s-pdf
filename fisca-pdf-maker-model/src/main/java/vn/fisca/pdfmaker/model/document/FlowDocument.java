package vn.fisca.pdfmaker.model.document;

import java.util.List;
import java.util.Objects;

/**
 * Logical representation of a flow-based document.
 *
 * <p>Flow documents consist of one or more sections. Each section owns its
 * page specification and ordered block content.</p>
 *
 * @param sections ordered document sections
 */
public record FlowDocument(
        List<SectionNode> sections
) implements LogicalDocument {

    /**
     * Creates a flow document.
     */
    public FlowDocument {
        Objects.requireNonNull(
                sections,
                "sections must not be null"
        );

        if (sections.isEmpty()) {
            throw new IllegalArgumentException(
                    "sections must not be empty"
            );
        }

        if (sections.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "sections must not contain null values"
            );
        }

        sections = List.copyOf(sections);
    }

    /**
     * Creates a flow document containing one section.
     *
     * @param section section
     * @return flow document
     */
    public static FlowDocument of(SectionNode section) {
        Objects.requireNonNull(
                section,
                "section must not be null"
        );

        return new FlowDocument(List.of(section));
    }
}