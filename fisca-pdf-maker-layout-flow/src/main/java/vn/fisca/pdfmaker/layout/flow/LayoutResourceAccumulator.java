package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutFragment;
import vn.fisca.pdfmaker.model.layout.FontResource;
import vn.fisca.pdfmaker.model.layout.FontResourceId;
import vn.fisca.pdfmaker.model.layout.ImageResource;
import vn.fisca.pdfmaker.model.layout.ImageResourceId;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Per-layout resource collection preserving deterministic insertion order.
 */
final class LayoutResourceAccumulator {

    private final Map<FontResourceId, FontResource> fonts =
            new LinkedHashMap<>();

    private final Map<ImageResourceId, ImageResource> images =
            new LinkedHashMap<>();

    void add(LayoutFragment fragment)
            throws LayoutException {
        Objects.requireNonNull(
                fragment,
                "fragment must not be null"
        );

        for (FontResource resource
                : fragment.fontResources()) {
            addFont(resource);
        }

        for (ImageResource resource
                : fragment.imageResources()) {
            addImage(resource);
        }
    }

    List<FontResource> fontResources() {
        return List.copyOf(fonts.values());
    }

    List<ImageResource> imageResources() {
        return List.copyOf(images.values());
    }

    private void addFont(
            FontResource candidate
    ) throws LayoutException {
        FontResource existing =
                fonts.putIfAbsent(
                        candidate.id(),
                        candidate
                );

        if (existing != null
                && !sameFont(existing, candidate)) {
            throw new LayoutException(
                    "Conflicting font resources use id: "
                            + candidate.id().value()
            );
        }
    }

    private void addImage(
            ImageResource candidate
    ) throws LayoutException {
        ImageResource existing =
                images.putIfAbsent(
                        candidate.id(),
                        candidate
                );

        if (existing != null
                && !sameImage(existing, candidate)) {
            throw new LayoutException(
                    "Conflicting image resources use id: "
                            + candidate.id().value()
            );
        }
    }

    private static boolean sameFont(
            FontResource first,
            FontResource second
    ) {
        return first.postScriptName()
                .equals(second.postScriptName())
                && Arrays.equals(
                first.data(),
                second.data()
        );
    }

    private static boolean sameImage(
            ImageResource first,
            ImageResource second
    ) {
        return first.mediaType()
                .equals(second.mediaType())
                && Arrays.equals(
                first.data(),
                second.data()
        );
    }
}