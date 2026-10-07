package vn.fisca.pdf.manipulation;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where the parts of a split go. Each part is opened, written and closed before the next is built, so the parts never
 * have to be held together in memory.
 */
@FunctionalInterface
public interface PdfSplitTarget {

    /** @param part 0-based part number; the manipulator closes the returned stream */
    OutputStream open(int part, PdfPageRange range) throws IOException;

    /** Files {@code part-001.pdf}, {@code part-002.pdf}... in {@code directory} (created when missing). */
    static PdfSplitTarget toDirectory(Path directory) {
        return (part, range) -> {
            Files.createDirectories(directory);
            return Files.newOutputStream(directory.resolve("part-%03d.pdf".formatted(part + 1)));
        };
    }
}
