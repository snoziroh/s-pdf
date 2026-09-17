package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable registry of font faces available to the rendering engine.
 *
 * <p>The registry rejects ambiguous registrations having the same family,
 * weight and slant. This ensures that an exact style lookup has a
 * deterministic result.</p>
 */
public final class FontRegistry {

    private final List<FontFace> faces;

    /**
     * Creates a registry from available font faces.
     *
     * @param faces font faces
     */
    public FontRegistry(
            List<? extends FontFace> faces
    ) {
        Objects.requireNonNull(
                faces,
                "faces must not be null"
        );

        List<FontFace> copied =
                new ArrayList<>(faces.size());

        Set<String> postScriptNames =
                new HashSet<>();

        Set<FaceKey> faceKeys =
                new HashSet<>();

        for (FontFace face : faces) {
            Objects.requireNonNull(
                    face,
                    "faces must not contain null"
            );

            String postScriptKey =
                    face.postScriptName()
                            .toLowerCase(
                                    java.util.Locale.ROOT
                            );

            if (!postScriptNames.add(postScriptKey)) {
                throw new IllegalArgumentException(
                        "Duplicate PostScript font name: "
                                + face.postScriptName()
                );
            }

            FaceKey key = FaceKey.from(face);

            if (!faceKeys.add(key)) {
                throw new IllegalArgumentException(
                        "Ambiguous font face registration for family "
                                + face.family().name()
                                + ", weight "
                                + face.weight().value()
                                + ", slant "
                                + face.slant()
                );
            }

            copied.add(face);
        }

        this.faces = List.copyOf(copied);
    }

    /**
     * Returns every registered font face.
     *
     * @return immutable face list
     */
    public List<FontFace> faces() {
        return faces;
    }

    /**
     * Returns registered faces belonging to a family.
     *
     * <p>Family lookup is case-insensitive and deterministic.</p>
     *
     * @param family family to query
     * @return immutable matching face list
     */
    public List<FontFace> facesFor(
            FontFamily family
    ) {
        Objects.requireNonNull(
                family,
                "family must not be null"
        );

        String key = family.normalizedKey();

        return faces.stream()
                .filter(face ->
                        face.family()
                                .normalizedKey()
                                .equals(key)
                )
                .toList();
    }

    /**
     * Determines whether the registry contains any face for a family.
     *
     * @param family font family
     * @return {@code true} when at least one face exists
     */
    public boolean containsFamily(
            FontFamily family
    ) {
        return !facesFor(family).isEmpty();
    }

    private record FaceKey(
            String family,
            FontWeight weight,
            FontSlant slant
    ) {

        private static FaceKey from(
                FontFace face
        ) {
            return new FaceKey(
                    face.family().normalizedKey(),
                    face.weight(),
                    face.slant()
            );
        }
    }
}