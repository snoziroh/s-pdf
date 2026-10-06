package vn.fisca.pdf.writer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Fonts already redistributed in this repository (licences beside them); see fisca-font-engine's TestFonts. */
final class TestFonts {

    private TestFonts() {
    }

    static byte[] bundled(String name) {
        return read(Path.of(System.getProperty("fisca.fonts.dir"), name));
    }

    static byte[] noto(String name) {
        return read(Path.of(System.getProperty("fisca.notofonts.dir"), name));
    }

    private static byte[] read(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
