package vn.fisca.pdfmaker.core;

import java.io.IOException;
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
    private final String collectionFontName;
    private volatile byte[] bytes;

    private FontProgram(
            String family,
            boolean bold,
            boolean italic,
            int weight,
            Path path,
            byte[] bytes,
            String collectionFontName
    ) {
        this.family = Objects.requireNonNull(family, "family must not be null");
        this.bold = bold;
        this.italic = italic;
        this.weight = weight;
        this.path = path;
        this.bytes = bytes;
        this.collectionFontName = collectionFontName;
    }

    static FontProgram ofBytes(String family, boolean bold, boolean italic, byte[] bytes) {
        return new FontProgram(family, bold, italic, bold ? 700 : 400, null, bytes, null);
    }

    static FontProgram ofFile(String family, boolean bold, boolean italic, int weight, Path path) {
        return new FontProgram(family, bold, italic, weight, path, null, null);
    }

    static FontProgram ofCollection(
            String family,
            boolean bold,
            boolean italic,
            int weight,
            Path path,
            String postScriptName
    ) {
        return new FontProgram(family, bold, italic, weight, path, null, postScriptName);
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

    /** Shared, never modified by callers in this package. */
    byte[] bytes() {
        byte[] loaded = bytes;

        if (loaded == null) {
            synchronized (this) {
                if (bytes == null) {
                    try {
                        bytes = Files.readAllBytes(path);
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }

                loaded = bytes;
            }
        }

        return loaded;
    }

    @Override
    public String toString() {
        return family + (bold ? " Bold" : "") + (italic ? " Italic" : "")
                + (path == null ? "" : " (" + path + ")");
    }
}
