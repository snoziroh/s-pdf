package vn.fisca.pdfmaker.core;

import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Finds the font program for a family a document asks for.
 *
 * <p>Lookup order: fonts shipped with or configured for the library, fonts
 * installed on the machine, then Google Fonts (downloaded once into a disk
 * cache). When none has the family, the nearest available family is used —
 * a metric-compatible open substitute where one exists, otherwise a generic
 * serif, monospace or sans family — and the resolution is marked as a
 * substitution so renderers can warn.</p>
 *
 * <p>A candidate is accepted only when its regular face can encode
 * Vietnamese, so a Latin-only font never turns Vietnamese text into '?'.
 * Symbol fonts are never resolved: renderers already map their bullets to
 * Unicode drawn with the default family.</p>
 *
 * <p>Instances are thread-safe and meant to be shared by renderers.</p>
 */
final class FontLibrary {

    static final String DEFAULT_FAMILY = "Noto Sans";

    /** Letters that must be encodable, covering every Vietnamese vowel form and đ. */
    private static final String VIETNAMESE_PROBE = "AaĂăÂâĐđÊêÔôƠơƯưÁàẢãẠấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩị"
            + "óòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ";
    private static final Duration GOOGLE_RETRY_AFTER_FAILURE = Duration.ofMinutes(5);

    private static final Set<String> SYMBOL_FAMILIES = Set.of(
            "symbol", "wingdings", "wingdings 2", "wingdings 3", "webdings", "marlett",
            "ms outlook", "bookshelf symbol 7", "mt extra", "zapf dingbats", "zapfdingbats");

    private static final Map<String, List<String>> SUBSTITUTES = Map.ofEntries(
            Map.entry("calibri", List.of("Carlito")),
            Map.entry("calibri light", List.of("Carlito")),
            Map.entry("cambria", List.of("Caladea")),
            Map.entry("constantia", List.of("Caladea")),
            Map.entry("arial", List.of("Liberation Sans", "Arimo")),
            Map.entry("helvetica", List.of("Liberation Sans", "Arimo")),
            Map.entry("helvetica neue", List.of("Liberation Sans", "Arimo")),
            Map.entry("microsoft sans serif", List.of("Liberation Sans", "Arimo")),
            Map.entry("ms sans serif", List.of("Liberation Sans", "Arimo")),
            Map.entry("arial narrow", List.of("Liberation Sans Narrow", "Archivo Narrow", "Arimo")),
            Map.entry("times new roman", List.of("Liberation Serif", "Tinos")),
            Map.entry("times", List.of("Liberation Serif", "Tinos")),
            Map.entry("courier new", List.of("Liberation Mono", "Cousine")),
            Map.entry("courier", List.of("Liberation Mono", "Cousine")),
            Map.entry("lucida console", List.of("Cousine")),
            Map.entry("consolas", List.of("Inconsolata", "Cousine")),
            Map.entry("georgia", List.of("Gelasio")),
            Map.entry("segoe ui", List.of("Selawik", "Open Sans")),
            Map.entry("candara", List.of("Open Sans")),
            Map.entry("corbel", List.of("Open Sans")),
            Map.entry("lucida sans", List.of("Open Sans")),
            Map.entry("lucida sans unicode", List.of("Open Sans")),
            Map.entry("tahoma", List.of("PT Sans", "Open Sans")),
            Map.entry("verdana", List.of("PT Sans", "Open Sans")),
            Map.entry("trebuchet ms", List.of("Fira Sans")),
            Map.entry("comic sans ms", List.of("Comic Neue")),
            Map.entry("century gothic", List.of("Questrial", "Montserrat")),
            Map.entry("futura", List.of("Jost")),
            Map.entry("gill sans", List.of("Lato")),
            Map.entry("gill sans mt", List.of("Lato")),
            Map.entry("franklin gothic", List.of("Libre Franklin")),
            Map.entry("franklin gothic book", List.of("Libre Franklin")),
            Map.entry("franklin gothic medium", List.of("Libre Franklin")),
            Map.entry("impact", List.of("Oswald")),
            Map.entry("garamond", List.of("EB Garamond")),
            Map.entry("palatino linotype", List.of("EB Garamond")),
            Map.entry("book antiqua", List.of("EB Garamond")),
            Map.entry("bookman old style", List.of("Libre Baskerville")),
            Map.entry("baskerville old face", List.of("Libre Baskerville")));

    private static final List<String> GLYPH_FALLBACK_FAMILIES = List.of(
            "Segoe UI Symbol", FontCatalog.GLYPH_FALLBACK_FAMILY);

    private static final List<String> MONOSPACE_HINTS = List.of(
            "mono", "code", "courier", "consol", "console", "typewriter");
    private static final List<String> SERIF_HINTS = List.of(
            "serif", "times", "roman", "garamond", "book", "georgia", "cambria", "minion", "baskerville",
            "bodoni", "caslon", "didot", "palatino", "schoolbook", "antiqua", "century", "mincho", "song");

    private final FontFamilyFaces defaults;
    private final boolean fixed;
    private final FontCatalog library;
    private final Supplier<FontCatalog> system;
    private final GoogleFontsDownloader google;
    private final Clock clock;
    private final Map<String, Resolution> resolutions = new ConcurrentHashMap<>();
    private final Map<FontProgram, Boolean> coverage = new ConcurrentHashMap<>();
    private volatile Instant googleUnavailableUntil = Instant.MIN;

    private FontLibrary(
            FontFamilyFaces defaults,
            boolean fixed,
            FontCatalog library,
            Supplier<FontCatalog> system,
            GoogleFontsDownloader google,
            Clock clock
    ) {
        this.defaults = defaults;
        this.fixed = fixed;
        this.library = library;
        this.system = system;
        this.google = google;
        this.clock = clock;
    }

    /** Every family is drawn with the given Noto Sans faces and nothing is reported as substituted. */
    static FontLibrary fixed(NotoSansFontSet fonts) {
        return new FontLibrary(faces(fonts), true, FontCatalog.empty(), null, null, Clock.systemUTC());
    }

    /**
     * @param library fonts configured for the library, searched first
     * @param system installed fonts, scanned on first use; null disables them
     * @param google Google Fonts downloader; null disables downloads
     */
    static FontLibrary chain(
            NotoSansFontSet defaults,
            FontCatalog library,
            Supplier<FontCatalog> system,
            GoogleFontsDownloader google,
            Clock clock
    ) {
        FontFamilyFaces defaultFaces = faces(defaults);
        FontCatalog catalog = Objects.requireNonNull(library, "library must not be null");

        if (catalog.family(DEFAULT_FAMILY) == null) {
            catalog.add(defaultFaces.regular(), 5);
            catalog.add(defaultFaces.bold(), 5);
            catalog.add(defaultFaces.italic(), 5);
            catalog.add(defaultFaces.boldItalic(), 5);
        }

        return new FontLibrary(defaultFaces, false, catalog, memoize(system), google, clock);
    }

    /** Directories where the operating system and users install fonts. */
    static List<Path> systemFontDirectories() {
        List<Path> directories = new ArrayList<>();
        String home = System.getProperty("user.home");
        String windows = System.getenv("WINDIR");
        String localAppData = System.getenv("LOCALAPPDATA");

        if (windows != null) {
            directories.add(Path.of(windows, "Fonts"));
        }

        if (localAppData != null) {
            directories.add(Path.of(localAppData, "Microsoft", "Windows", "Fonts"));
            // Office downloads cloud fonts such as Aptos here.
            directories.add(Path.of(localAppData, "Microsoft", "FontCache", "4", "CloudFonts"));
        }

        directories.add(Path.of("/System/Library/Fonts"));
        directories.add(Path.of("/Library/Fonts"));
        directories.add(Path.of("/usr/share/fonts"));
        directories.add(Path.of("/usr/local/share/fonts"));

        if (home != null) {
            directories.add(Path.of(home, "Library", "Fonts"));
            directories.add(Path.of(home, ".fonts"));
            directories.add(Path.of(home, ".local", "share", "fonts"));
        }

        return directories;
    }

    FontFamilyFaces defaults() {
        return defaults;
    }

    /**
     * The face that draws characters a text font has no glyph for, or null
     * when none is available (a fixed library, or no bundled or installed
     * candidate).
     *
     * <p>Word falls back to Segoe UI Symbol for symbols such as ☐, ☒ and →
     * that Cambria, Times New Roman or Calibri lack, so an installed Segoe UI
     * Symbol comes first; a server without Microsoft fonts uses the bundled
     * DejaVu Sans. Neither is a text face, so the Vietnamese check of
     * {@link #resolve} does not apply.</p>
     */
    FontProgram glyphFallback() {
        if (fixed) {
            return null;
        }

        for (String family : GLYPH_FALLBACK_FAMILIES) {
            FontFamilyFaces faces = library.family(family);

            if (faces == null && system != null) {
                faces = system.get().family(family);
            }

            if (faces != null) {
                return faces.face(false, false);
            }
        }

        return null;
    }

    Resolution resolve(String family) {
        if (fixed || family == null || family.isBlank()
                // Unresolved theme references such as "+mn-lt".
                || family.startsWith("+")
                || SYMBOL_FAMILIES.contains(FontCatalog.key(family))) {
            return new Resolution(family, DEFAULT_FAMILY, defaults, Source.DEFAULT);
        }

        String key = FontCatalog.key(family);
        Resolution cached = resolutions.get(key);

        if (cached != null) {
            return cached;
        }

        boolean[] googleFailed = new boolean[1];
        Resolution resolution = find(family, googleFailed);

        // A result reached only because Google was unreachable is retried by later renders.
        if (!googleFailed[0] || resolution.source() != Source.NEAREST) {
            resolutions.put(key, resolution);
        }

        return resolution;
    }

    /**
     * Whether text in {@code family} renders in that family or a
     * metric-compatible substitute. A fixed library and symbol families
     * count as available: nothing else would be chosen for them.
     */
    boolean available(String family) {
        Resolution resolution = resolve(family);

        return resolution.source() != Source.NEAREST
                || metricCompatible(family, resolution.family());
    }

    /**
     * Whether {@code used} is a metric-compatible substitute of
     * {@code requested} (Times New Roman drawn with Liberation Serif), so
     * text keeps the widths, line breaks and positions of the original.
     */
    static boolean metricCompatible(String requested, String used) {
        return requested != null && used != null
                && SUBSTITUTES.getOrDefault(FontCatalog.key(requested), List.of()).contains(used);
    }

    /** Where a family is looked up, for messages: "the library, on this machine or on Google Fonts". */
    String searchedSources() {
        List<String> sources = new ArrayList<>();
        sources.add("the library");

        if (system != null) {
            sources.add("on this machine");
        }

        if (google != null) {
            sources.add("on Google Fonts");
        }

        return sources.size() == 1
                ? sources.getFirst()
                : String.join(", ", sources.subList(0, sources.size() - 1)) + " or " + sources.getLast();
    }

    private Resolution find(String family, boolean[] googleFailed) {
        Resolution exact = byName(family, family, googleFailed);

        if (exact != null) {
            return exact;
        }

        // An installed metric-compatible substitute beats downloading another one.
        for (String candidate : SUBSTITUTES.getOrDefault(FontCatalog.key(family), List.of())) {
            Resolution nearest = local(family, candidate);

            if (nearest != null) {
                return new Resolution(family, nearest.family(), nearest.faces(), Source.NEAREST);
            }
        }

        for (String candidate : nearestCandidates(family)) {
            Resolution nearest = byName(family, candidate, googleFailed);

            if (nearest != null) {
                return new Resolution(family, nearest.family(), nearest.faces(), Source.NEAREST);
            }
        }

        return new Resolution(family, DEFAULT_FAMILY, defaults, Source.NEAREST);
    }

    private Resolution local(String requested, String family) {
        FontFamilyFaces faces = library.family(family);

        if (usable(faces)) {
            return new Resolution(requested, family, faces, Source.LIBRARY);
        }

        faces = system == null ? null : system.get().family(family);

        return usable(faces) ? new Resolution(requested, family, faces, Source.SYSTEM) : null;
    }

    private Resolution byName(String requested, String family, boolean[] googleFailed) {
        Resolution local = local(requested, family);

        if (local != null) {
            return local;
        }

        FontFamilyFaces faces;

        if (google == null || clock.instant().isBefore(googleUnavailableUntil)) {
            googleFailed[0] |= google != null;
            return null;
        }

        try {
            faces = google.fetch(family);
        } catch (IOException | RuntimeException unavailable) {
            googleUnavailableUntil = clock.instant().plus(GOOGLE_RETRY_AFTER_FAILURE);
            googleFailed[0] = true;
            return null;
        }

        return usable(faces) ? new Resolution(requested, family, faces, Source.GOOGLE_FONTS) : null;
    }

    static List<String> nearestCandidates(String family) {
        String key = FontCatalog.key(family);
        List<String> candidates = new ArrayList<>(SUBSTITUTES.getOrDefault(key, List.of()));
        boolean sansSerif = key.contains("sans");

        if (MONOSPACE_HINTS.stream().anyMatch(key::contains)) {
            candidates.addAll(List.of("Liberation Mono", "Cousine", "Noto Sans Mono"));
        } else if (!sansSerif && SERIF_HINTS.stream().anyMatch(key::contains)) {
            candidates.addAll(List.of("Liberation Serif", "Tinos", "Noto Serif"));
        }

        candidates.add(DEFAULT_FAMILY);

        return candidates;
    }

    private boolean usable(FontFamilyFaces faces) {
        return faces != null && coverage.computeIfAbsent(
                faces.face(false, false), FontLibrary::coversVietnamese);
    }

    private static boolean coversVietnamese(FontProgram face) {
        try {
            if (face.collectionFontName() == null) {
                try (TrueTypeFont font = new TTFParser(true).parse(new RandomAccessReadBuffer(face.bytes()))) {
                    return covers(font);
                }
            }

            try (TrueTypeCollection collection =
                         new TrueTypeCollection(new ByteArrayInputStream(face.bytes()))) {
                TrueTypeFont font = collection.getFontByName(face.collectionFontName());

                return font != null && covers(font);
            }
        } catch (IOException | RuntimeException unreadable) {
            return false;
        }
    }

    private static boolean covers(TrueTypeFont font) throws IOException {
        CmapLookup cmap = font.getUnicodeCmapLookup(false);

        return cmap != null && VIETNAMESE_PROBE.codePoints().allMatch(codePoint -> cmap.getGlyphId(codePoint) != 0);
    }

    private static FontFamilyFaces faces(NotoSansFontSet fonts) {
        Objects.requireNonNull(fonts, "fonts must not be null");

        return new FontFamilyFaces(
                FontProgram.ofBytes(DEFAULT_FAMILY, false, false, fonts.regular()),
                FontProgram.ofBytes(DEFAULT_FAMILY, true, false, fonts.bold()),
                FontProgram.ofBytes(DEFAULT_FAMILY, false, true, fonts.italic()),
                FontProgram.ofBytes(DEFAULT_FAMILY, true, true, fonts.boldItalic()));
    }

    private static Supplier<FontCatalog> memoize(Supplier<FontCatalog> supplier) {
        if (supplier == null) {
            return null;
        }

        return new Supplier<>() {
            private volatile FontCatalog value;

            @Override
            public FontCatalog get() {
                FontCatalog loaded = value;

                if (loaded == null) {
                    synchronized (this) {
                        if (value == null) {
                            value = supplier.get();
                        }

                        loaded = value;
                    }
                }

                return loaded;
            }
        };
    }

    enum Source {
        /** No family requested, a symbol font, or a fixed-font renderer. */
        DEFAULT,
        LIBRARY,
        SYSTEM,
        GOOGLE_FONTS,
        /** The requested family was not found anywhere; the nearest one is used. */
        NEAREST
    }

    /**
     * @param requested family named by the document
     * @param family family actually drawn
     */
    record Resolution(String requested, String family, FontFamilyFaces faces, Source source) {

        boolean substituted() {
            return source == Source.NEAREST;
        }
    }
}
