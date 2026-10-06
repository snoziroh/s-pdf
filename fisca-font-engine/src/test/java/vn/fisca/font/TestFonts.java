package vn.fisca.font;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Test fonts already redistributed in this repository (never downloaded): Liberation Sans/Serif/Mono, Carlito and
 * DejaVu Sans under fisca-pdf-maker-core's bundled fonts (licences next to them), Noto Sans (OFL) under
 * fixtures/corpus/fonts. Liberation Sans Regular is the primary fixture: metric-compatible with Arial, so its widths
 * are known independently of any parser.
 */
final class TestFonts {

    static final String LIBERATION_SANS = "LiberationSans-Regular.ttf";

    private TestFonts() {
    }

    static byte[] bundled(String name) {
        return read(Path.of(System.getProperty("fisca.fonts.dir"), name));
    }

    static byte[] noto(String name) {
        return read(Path.of(System.getProperty("fisca.notofonts.dir"), name));
    }

    static FontFace liberationSans() {
        return FontFaces.load(bundled(LIBERATION_SANS));
    }

    private static byte[] read(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
