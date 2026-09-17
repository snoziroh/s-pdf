package vn.fisca.pdfmaker.model.layout;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Complete immutable fixed-layout document produced by the layout pipeline.
 *
 * <p>This type is intended to be the only document model consumed by the
 * future PDF rendering layer. It contains fixed pages together with the
 * font and image resources referenced by page drawing commands.</p>
 *
 * @param pages ordered fixed pages
 * @param fontResources font resources referenced by glyph commands
 * @param imageResources image resources referenced by image commands
 */
public record PagedDocument(
        List<FixedPage> pages,
        List<FontResource> fontResources,
        List<ImageResource> imageResources
) {

    public PagedDocument {
        Objects.requireNonNull(pages, "pages must not be null");
        Objects.requireNonNull(
                fontResources,
                "fontResources must not be null"
        );
        Objects.requireNonNull(
                imageResources,
                "imageResources must not be null"
        );

        pages = List.copyOf(pages);
        fontResources = List.copyOf(fontResources);
        imageResources = List.copyOf(imageResources);

        if (pages.isEmpty()) {
            throw new IllegalArgumentException(
                    "PagedDocument must contain at least one page"
            );
        }

        Set<FontResourceId> fontIds =
                validateUniqueFontResources(fontResources);

        Set<ImageResourceId> imageIds =
                validateUniqueImageResources(imageResources);

        validateResourceReferences(
                pages,
                fontIds,
                imageIds
        );
    }

    private static Set<FontResourceId> validateUniqueFontResources(
            List<FontResource> resources
    ) {
        Set<FontResourceId> ids = new HashSet<>();

        for (FontResource resource : resources) {
            Objects.requireNonNull(
                    resource,
                    "fontResources must not contain null"
            );

            if (!ids.add(resource.id())) {
                throw new IllegalArgumentException(
                        "Duplicate font resource id: "
                                + resource.id().value()
                );
            }
        }

        return ids;
    }

    private static Set<ImageResourceId> validateUniqueImageResources(
            List<ImageResource> resources
    ) {
        Set<ImageResourceId> ids = new HashSet<>();

        for (ImageResource resource : resources) {
            Objects.requireNonNull(
                    resource,
                    "imageResources must not contain null"
            );

            if (!ids.add(resource.id())) {
                throw new IllegalArgumentException(
                        "Duplicate image resource id: "
                                + resource.id().value()
                );
            }
        }

        return ids;
    }

    private static void validateResourceReferences(
            List<FixedPage> pages,
            Set<FontResourceId> fontIds,
            Set<ImageResourceId> imageIds
    ) {
        for (FixedPage page : pages) {
            Objects.requireNonNull(
                    page,
                    "pages must not contain null"
            );

            for (DrawingCommand command : page.commands()) {
                Objects.requireNonNull(
                        command,
                        "Page commands must not contain null"
                );

                switch (command) {
                    case DrawGlyphRun glyphRun ->
                            validateFontReference(
                                    glyphRun,
                                    fontIds
                            );

                    case DrawImage image ->
                            validateImageReference(
                                    image,
                                    imageIds
                            );

                    case DrawLine ignored -> {
                    }

                    case DrawRectangle ignored -> {
                    }

                    case DrawPath ignored -> {
                    }
                }
            }
        }
    }

    private static void validateFontReference(
            DrawGlyphRun glyphRun,
            Set<FontResourceId> fontIds
    ) {
        if (!fontIds.contains(glyphRun.fontResourceId())) {
            throw new IllegalArgumentException(
                    "Unknown font resource id: "
                            + glyphRun.fontResourceId().value()
            );
        }
    }

    private static void validateImageReference(
            DrawImage image,
            Set<ImageResourceId> imageIds
    ) {
        if (!imageIds.contains(image.imageResourceId())) {
            throw new IllegalArgumentException(
                    "Unknown image resource id: "
                            + image.imageResourceId().value()
            );
        }
    }
}