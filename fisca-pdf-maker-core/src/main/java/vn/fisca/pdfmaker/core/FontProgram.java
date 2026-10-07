package vn.fisca.pdfmaker.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * One embeddable TrueType face: a standalone font file or a member of a
 * TrueType collection.
 *
 * <p>File-backed faces read their bytes on first use and keep them, so a
 * scanned system font costs nothing until a document asks for it.</p>
 */
final class FontProgram {

    private final String family;
    private final boolean bold;
    private final boolean italic;
    private final int weight;
    private final Path path;
    private final String resource;
    private final String collectionFontName;
    private volatile byte[] bytes;
    private volatile vn.fisca.font.FontFace parsedFace;

    private FontProgram(
            String family,
            boolean bold,
            boolean italic,
            int weight,
            Path path,
            String resource,
            byte[] bytes,
            String collectionFontName
    ) {
        this.family = Objects.requireNonNull(family, "family must not be null");
        this.bold = bold;
        this.italic = italic;
        this.weight = weight;
        this.path = path;
        this.resource = resource;
        this.bytes = bytes;
        this.collectionFontName = collectionFontName;
    }

    static FontProgram ofBytes(String family, boolean bold, boolean italic, byte[] bytes) {
        return new FontProgram(family, bold, italic, bold ? 700 : 400, null, null, bytes, null);
    }

    static FontProgram ofFile(String family, boolean bold, boolean italic, int weight, Path path) {
        return new FontProgram(family, bold, italic, weight, path, null, null, null);
    }

    /** A face packaged with the library, read from the classpath on first use. */
    static FontProgram ofResource(String family, boolean bold, boolean italic, String resource) {
        return new FontProgram(family, bold, italic, bold ? 700 : 400, null, resource, null, null);
    }

    static FontProgram ofCollection(
            String family,
            boolean bold,
            boolean italic,
            int weight,
            Path path,
            String postScriptName
    ) {
        return new FontProgram(family, bold, italic, weight, path, null, null, postScriptName);
    }

    String family() {
        return family;
    }

    boolean bold() {
        return bold;
    }

    boolean italic() {
        return italic;
    }

    int weight() {
        return weight;
    }

    /** PostScript name inside a TrueType collection, or null for a standalone font. */
    String collectionFontName() {
        return collectionFontName;
    }

    /**
     * Whether the font engine can measure and embed this face. A collection member is discovered (the family exists and
     * its style is known) but not renderable.
     */
    boolean renderable() {
        return collectionFontName == null;
    }

    /** Shared, never modified by callers in this package. */
    byte[] bytes() {
        byte[] loaded = bytes;

        if (loaded == null) {
            synchronized (this) {
                if (bytes == null) {
                    try {
                        bytes = path != null ? Files.readAllBytes(path) : readResource(resource);
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }

                loaded = bytes;
            }
        }

        return loaded;
    }

    /** Immutable parsed face reused across documents; never caches a PDF handle. */
    vn.fisca.font.FontFace face() {
        var loaded = parsedFace;
        if (loaded == null) synchronized (this) {
            if (parsedFace == null) parsedFace = vn.fisca.font.FontFaces.load(bytes());
            loaded = parsedFace;
        }
        return loaded;
    }

    private static byte[] readResource(String resource) throws IOException {
        try (InputStream stream = FontProgram.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("Bundled font is missing: " + resource);
            }

            return stream.readAllBytes();
        }
    }

    @Override
    public String toString() {
        return family + (bold ? " Bold" : "") + (italic ? " Italic" : "")
                + (path != null ? " (" + path + ")" : resource != null ? " (" + resource + ")" : "");
    }
}
