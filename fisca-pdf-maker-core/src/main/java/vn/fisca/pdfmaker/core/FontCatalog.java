package vn.fisca.pdfmaker.core;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Font families found in font files, indexed by family name.
 *
 * <p>Only faces the writers could embed are indexed: TrueType or CFF outlines
 * (CFF2 variable fonts are skipped) whose OS/2 embedding flags allow embedding. Members of
 * TrueType collections are indexed too but are not renderable, so a family whose
 * Regular face lives in a collection is known to exist instead of being drawn
 * silently with another style. Each face
 * is registered under its legacy family name and, when present, its
 * typographic family name, so "Segoe UI Semibold" and "Segoe UI" both
 * resolve.</p>
 */
final class FontCatalog {

    private static final int MAX_SCAN_DEPTH = 6;
    private static final String BUNDLED_FONT_DIRECTORY = "/vn/fisca/pdfmaker/core/fonts/";
    /** Family name and file prefix of each face set in {@link #BUNDLED_FONT_DIRECTORY}. */
    private static final String[][] BUNDLED_FAMILIES = {
            {"Liberation Serif", "LiberationSerif"},
            {"Liberation Sans", "LiberationSans"},
            {"Liberation Mono", "LiberationMono"},
            {"Carlito", "Carlito"}
    };

    static final String GLYPH_FALLBACK_FAMILY = "DejaVu Sans";

    private final Map<String, Family> families = new ConcurrentHashMap<>();

    static FontCatalog empty() {
        return new FontCatalog();
    }

    /** Indexes every font file below the given directories; unreadable files are skipped. */
    static FontCatalog scan(List<Path> directories) {
        FontCatalog catalog = new FontCatalog();

        for (Path directory : directories) {
            if (directory == null || !Files.isDirectory(directory)) {
                continue;
            }

            try (Stream<Path> files = Files.walk(directory, MAX_SCAN_DEPTH)) {
                files.filter(Files::isRegularFile).forEach(catalog::addFile);
            } catch (IOException | RuntimeException ignored) {
                // A directory we cannot list simply contributes no fonts.
            }
        }

        return catalog;
    }

    /**
     * Adds the metric-compatible open families packaged with the library
     * (Liberation Serif/Sans/Mono for Times New Roman, Arial and Courier New;
     * Carlito for Calibri). Faces already in the catalog keep precedence.
     */
    FontCatalog addBundledFonts() {
        for (String[] family : BUNDLED_FAMILIES) {
            String name = family[0];
            String file = family[1];

            add(FontProgram.ofResource(name, false, false, BUNDLED_FONT_DIRECTORY + file + "-Regular.ttf"), 5);
            add(FontProgram.ofResource(name, true, false, BUNDLED_FONT_DIRECTORY + file + "-Bold.ttf"), 5);
            add(FontProgram.ofResource(name, false, true, BUNDLED_FONT_DIRECTORY + file + "-Italic.ttf"), 5);
            add(FontProgram.ofResource(name, true, true, BUNDLED_FONT_DIRECTORY + file + "-BoldItalic.ttf"), 5);
        }

        // Symbols and arrows the text fonts lack (see FontLibrary#glyphFallback); one face is enough.
        add(FontProgram.ofResource(GLYPH_FALLBACK_FAMILY, false, false, BUNDLED_FONT_DIRECTORY + "DejaVuSans.ttf"), 5);

        return this;
    }

    void add(FontProgram face, int widthClass) {
        families.computeIfAbsent(key(face.family()), ignored -> new Family())
                .offer(face, widthClass);
    }

    /** Faces of a family, or null when the catalog has none. */
    FontFamilyFaces family(String name) {
        Family family = name == null ? null : families.get(key(name));

        return family == null ? null : family.faces();
    }

    static String key(String family) {
        return family.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private void addFile(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);

        if (!name.endsWith(".ttf") && !name.endsWith(".otf") && !name.endsWith(".ttc")) return;
        try {
            for (var face : vn.fisca.font.discovery.InstalledFontScanners.scan(file)) {
                add(face.collectionName()==null
                        ? FontProgram.ofFile(face.family(),face.bold(),face.italic(),face.weight(),file)
                        : FontProgram.ofCollection(face.family(),face.bold(),face.italic(),face.weight(),file,face.collectionName()),
                        face.widthClass());
            }
        } catch (IOException | RuntimeException ignored) {
            // CFF outlines, damaged files and unsupported tables are not indexed.
        }
    }

    /** Best face per style slot: nearest to weight 400/700 and to normal width. */
    private static final class Family {

        private final FontProgram[] faces = new FontProgram[4];
        private final int[] scores = new int[4];

        synchronized void offer(FontProgram face, int widthClass) {
            int slot = (face.bold() ? 1 : 0) + (face.italic() ? 2 : 0);
            int score = Math.abs(face.weight() - (face.bold() ? 700 : 400))
                    + Math.abs(widthClass - 5) * 100;

            if (faces[slot] != null && faces[slot].standalone() != face.standalone()) {
                // A file of its own beats a collection member, whatever their weights: it is cheaper to load.
                if (face.standalone()) {
                    faces[slot] = face;
                    scores[slot] = score;
                }

                return;
            }

            if (faces[slot] == null || score < scores[slot]) {
                faces[slot] = face;
                scores[slot] = score;
            }
        }

        synchronized FontFamilyFaces faces() {
            return FontFamilyFaces.of(faces[0], faces[1], faces[2], faces[3]);
        }
    }
}
