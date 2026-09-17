package vn.fisca.pdfmaker.model.layout;

import java.util.Objects;

/**
 * Immutable font-program resource required by fixed-layout glyph commands.
 *
 * <p>The font engine created in a later step will resolve fonts and provide
 * these bytes. The PDF renderer may then embed or subset the font without
 * performing font matching itself.</p>
 *
 * @param id stable resource identifier
 * @param postScriptName PostScript name of the resolved font face
 * @param data complete font-program bytes
 */
public record FontResource(
        FontResourceId id,
        String postScriptName,
        byte[] data
) {

    public FontResource {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(
                postScriptName,
                "postScriptName must not be null"
        );
        Objects.requireNonNull(data, "data must not be null");

        postScriptName = postScriptName.trim();

        if (postScriptName.isEmpty()) {
            throw new IllegalArgumentException(
                    "postScriptName must not be blank"
            );
        }

        if (data.length == 0) {
            throw new IllegalArgumentException(
                    "Font resource data must not be empty"
            );
        }

        data = data.clone();
    }

    @Override
    public byte[] data() {
        return data.clone();
    }
}