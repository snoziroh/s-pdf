package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.font.FontFace;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.layout.FontResource;
import vn.fisca.pdfmaker.model.layout.FontResourceId;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Creates deterministic fixed-layout font resources from resolved fonts.
 */
final class FontResourceFactory {

    FontResource create(
            ResolvedFont resolvedFont
    ) throws LayoutException {
        Objects.requireNonNull(
                resolvedFont,
                "resolvedFont must not be null"
        );

        FontFace face = resolvedFont.face();
        byte[] fontData = face.data();

        return new FontResource(
                createId(
                        face.postScriptName(),
                        fontData
                ),
                face.postScriptName(),
                fontData
        );
    }

    private static FontResourceId createId(
            String postScriptName,
            byte[] fontData
    ) throws LayoutException {
        try {
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            digest.update(
                    postScriptName.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            digest.update((byte) 0);
            byte[] hash = digest.digest(fontData);

            return new FontResourceId(
                    "font-"
                            + HexFormat.of()
                            .formatHex(hash)
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new LayoutException(
                    "SHA-256 is unavailable for font resource identification",
                    exception
            );
        }
    }
}