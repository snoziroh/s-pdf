package vn.fisca.font.discovery;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Reads the identity of installed font files. The built-in {@link TrueTypeInstalledFontScanner} handles every
 * standalone file; other modules may register a scanner for formats the font engine does not parse (TrueType
 * collections) in {@code META-INF/services/vn.fisca.font.discovery.InstalledFontScanner}.
 */
public interface InstalledFontScanner {

    /** Whether this scanner handles the file, decided by its name only (no I/O). */
    boolean accepts(Path file);

    /** The faces to index; empty when the file holds nothing embeddable. */
    List<InstalledFontFace> scan(Path file) throws IOException;

    /** Whether a collection member covers every code point of {@code probe}; false when unsupported. */
    default boolean collectionCovers(byte[] collection, String member, String probe) throws IOException {
        return false;
    }
}
