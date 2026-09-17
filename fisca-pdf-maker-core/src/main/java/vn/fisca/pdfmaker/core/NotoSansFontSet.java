package vn.fisca.pdfmaker.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

/**
 * The four Noto Sans faces used by the DOCX renderer.
 *
 * <p>The font bytes are copied when supplied and when accessed so callers
 * cannot mutate a renderer's font configuration.</p>
 */
public final class NotoSansFontSet {

    private final byte[] regular;
    private final byte[] bold;
    private final byte[] italic;
    private final byte[] boldItalic;

    /**
     * Creates a complete Noto Sans font set.
     *
     * @param regular regular face bytes
     * @param bold bold face bytes
     * @param italic italic face bytes
     * @param boldItalic bold-italic face bytes
     */
    public NotoSansFontSet(
            byte[] regular,
            byte[] bold,
            byte[] italic,
            byte[] boldItalic
    ) {
        this.regular = copyRequired(regular, "regular");
        this.bold = copyRequired(bold, "bold");
        this.italic = copyRequired(italic, "italic");
        this.boldItalic = copyRequired(boldItalic, "boldItalic");
    }

    /**
     * Loads the four pinned Noto Sans faces from a directory.
     *
     * @param directory directory containing the corpus font files
     * @return loaded font set
     * @throws IOException when a font cannot be read
     */
    public static NotoSansFontSet fromDirectory(Path directory)
            throws IOException {
        Objects.requireNonNull(
                directory,
                "directory must not be null"
        );

        return new NotoSansFontSet(
                Files.readAllBytes(directory.resolve(
                        "NotoSans-Regular.ttf"
                )),
                Files.readAllBytes(directory.resolve(
                        "NotoSans-Bold.ttf"
                )),
                Files.readAllBytes(directory.resolve(
                        "NotoSans-Italic.ttf"
                )),
                Files.readAllBytes(directory.resolve(
                        "NotoSans-BoldItalic.ttf"
                ))
        );
    }

    /**
     * Loads the four Noto Sans faces packaged inside this library.
     *
     * @return bundled font set
     * @throws IOException when a packaged font is missing or unreadable
     */
    static NotoSansFontSet bundled() throws IOException {
        return new NotoSansFontSet(
                bundledFace("NotoSans-Regular.ttf"),
                bundledFace("NotoSans-Bold.ttf"),
                bundledFace("NotoSans-Italic.ttf"),
                bundledFace("NotoSans-BoldItalic.ttf")
        );
    }

    private static byte[] bundledFace(String fileName)
            throws IOException {
        try (InputStream stream = NotoSansFontSet.class
                .getResourceAsStream("fonts/" + fileName)) {
            if (stream == null) {
                throw new IOException(
                        "Bundled font is missing: " + fileName
                );
            }

            return stream.readAllBytes();
        }
    }

    static NotoSansFontSet regularOnly(byte[] regular) {
        return new NotoSansFontSet(
                regular,
                regular,
                regular,
                regular
        );
    }

    byte[] regular() {
        return Arrays.copyOf(regular, regular.length);
    }

    byte[] bold() {
        return Arrays.copyOf(bold, bold.length);
    }

    byte[] italic() {
        return Arrays.copyOf(italic, italic.length);
    }

    byte[] boldItalic() {
        return Arrays.copyOf(boldItalic, boldItalic.length);
    }

    private static byte[] copyRequired(
            byte[] value,
            String name
    ) {
        if (value == null || value.length == 0) {
            throw new IllegalArgumentException(
                    name + " font must not be null or empty"
            );
        }

        return Arrays.copyOf(value, value.length);
    }
}