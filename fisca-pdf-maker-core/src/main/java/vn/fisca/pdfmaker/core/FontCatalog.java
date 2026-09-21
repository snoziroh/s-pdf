package vn.fisca.pdfmaker.core;

import org.apache.fontbox.ttf.HeaderTable;
import org.apache.fontbox.ttf.NameRecord;
import org.apache.fontbox.ttf.NamingTable;
import org.apache.fontbox.ttf.OS2WindowsMetricsTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;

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
 * <p>Only faces PDFBox can embed are indexed: TrueType outlines (CFF-based
 * OpenType is skipped) whose OS/2 embedding flags allow embedding. Each face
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

        try {
            if (name.endsWith(".ttf") || name.endsWith(".otf")) {
                try (TrueTypeFont font = new TTFParser(true)
                        .parse(new RandomAccessReadBufferedFile(file))) {
                    index(font, file, false);
                }
            } else if (name.endsWith(".ttc")) {
                try (TrueTypeCollection collection = new TrueTypeCollection(file.toFile())) {
                    collection.processAllFonts(font -> index(font, file, true));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // CFF outlines, damaged files and unsupported tables are not indexed.
        }
    }

    private void index(TrueTypeFont font, Path file, boolean collection) throws IOException {
        if (!font.getTableMap().containsKey("glyf")) {
            return;
        }

        OS2WindowsMetricsTable os2 = font.getOS2Windows();
        NamingTable naming = font.getNaming();

        if (naming == null || (os2 != null && !embeddable(os2.getFsType()))) {
            return;
        }

        String family = windowsName(naming, NameRecord.NAME_FONT_FAMILY_NAME);
        String typographicFamily = windowsName(naming, 16);
        String subfamily = windowsName(naming, NameRecord.NAME_FONT_SUB_FAMILY_NAME);
        String style = subfamily == null ? "" : subfamily.toLowerCase(Locale.ROOT);
        int weight = os2 == null ? (style.contains("bold") ? 700 : 400) : os2.getWeightClass();
        int fsSelection = os2 == null ? 0 : os2.getFsSelection();
        HeaderTable header = font.getHeader();
        int macStyle = header == null ? 0 : header.getMacStyle();
        boolean bold = (fsSelection & 0x20) != 0 || (macStyle & 0x1) != 0 || weight >= 600;
        boolean italic = (fsSelection & 0x1) != 0 || (macStyle & 0x2) != 0
                || style.contains("italic") || style.contains("oblique");
        int widthClass = os2 == null ? 5 : os2.getWidthClass();

        for (String name : new String[] {family, typographicFamily}) {
            if (name == null || name.isBlank()) {
                continue;
            }

            add(collection
                            ? FontProgram.ofCollection(name, bold, italic, weight, file, font.getName())
                            : FontProgram.ofFile(name, bold, italic, weight, file),
                    widthClass);

            if (name.equalsIgnoreCase(typographicFamily)) {
                break;
            }
        }
    }

    /** Mirrors PDFBox: restricted-license and bitmap-only fonts cannot be embedded. */
    private static boolean embeddable(int fsType) {
        return (fsType & 0x000F) != 0x0002 && (fsType & 0x0200) == 0;
    }

    private static String windowsName(NamingTable naming, int nameId) {
        String value = naming.getName(nameId, NameRecord.PLATFORM_WINDOWS,
                NameRecord.ENCODING_WINDOWS_UNICODE_BMP, NameRecord.LANGUAGE_WINDOWS_EN_US);

        if (value == null) {
            value = naming.getName(nameId, NameRecord.PLATFORM_MACINTOSH,
                    NameRecord.ENCODING_MACINTOSH_ROMAN, NameRecord.LANGUAGE_MACINTOSH_ENGLISH);
        }

        return value == null ? null : value.trim();
    }

    /** Best face per style slot: nearest to weight 400/700 and to normal width. */
    private static final class Family {

        private final FontProgram[] faces = new FontProgram[4];
        private final int[] scores = new int[4];

        synchronized void offer(FontProgram face, int widthClass) {
            int slot = (face.bold() ? 1 : 0) + (face.italic() ? 2 : 0);
            int score = Math.abs(face.weight() - (face.bold() ? 700 : 400))
                    + Math.abs(widthClass - 5) * 100;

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
