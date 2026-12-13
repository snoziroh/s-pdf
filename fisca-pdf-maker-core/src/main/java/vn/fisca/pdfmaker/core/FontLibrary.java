package vn.fisca.pdfmaker.core;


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
            Map.entry("baskerville old face", List.of("Libre Baskerville")),
            Map.entry("arial unicode ms", List.of("Liberation Sans", "Arimo")),
            Map.entry("segoe ui semibold", List.of("Selawik", "Open Sans")),
            Map.entry("segoe ui light", List.of("Selawik", "Open Sans")),
            Map.entry("sf pro", List.of("Inter")),
            Map.entry("sf pro display", List.of("Inter")),
            Map.entry("sf pro text", List.of("Inter")),
            Map.entry("san francisco", List.of("Inter")),
            Map.entry("avenir", List.of("Nunito Sans")),
            Map.entry("avenir next", List.of("Nunito Sans")),
            Map.entry("myriad pro", List.of("PT Sans")),
            Map.entry("bahnschrift", List.of("Barlow")));

    /**
     * Prefixes of Vietnamese font foundries that publish Unicode versions of well-known families ("UTM Avo",
     * "SVN-Poppins", "iCiel Gotham"). When the prefixed name is not installed the family without the prefix is tried.
     */
    private static final java.util.regex.Pattern VIETNAMESE_FOUNDRY = java.util.regex.Pattern.compile(
            "(?i)^(utm|svn|icielvn|iciel|vnf|nvn|1ftv|fs|mj)[- _]+(.+)$");

    /**
     * Fonts tried in order for characters a text font lacks: symbols first (as Word uses Segoe UI Symbol), then the
     * fonts of other scripts that a Windows, macOS or Linux machine commonly has. Scripts that need shaping or
     * right-to-left ordering (Arabic, Hebrew, the Indic scripts) are left out on purpose: drawn letter by letter, left
     * to right, they would read wrongly, so they stay reported as missing instead.
     */
    private static final List<String> GLYPH_FALLBACK_FAMILIES = List.of(
            "Segoe UI Symbol", FontCatalog.GLYPH_FALLBACK_FAMILY,
            // Chinese, Japanese, Korean
            "Noto Sans SC", "Noto Sans JP", "Noto Sans KR", "Noto Sans TC",
            "Noto Sans CJK SC", "Noto Sans CJK JP", "Noto Sans CJK KR", "Noto Sans CJK TC",
            "Microsoft YaHei", "SimSun", "NSimSun",
            "Yu Gothic", "Meiryo", "MS Gothic", "MS Mincho", "Malgun Gothic", "Gulim", "Batang",
            "Microsoft JhengHei", "PMingLiU", "MingLiU", "WenQuanYi Zen Hei", "WenQuanYi Micro Hei",
            "Droid Sans Fallback", "Arial Unicode MS",
            // Thai, Lao, Khmer, Myanmar
            "Noto Sans Thai", "Leelawadee UI", "Leelawadee", "Tahoma", "Garuda", "Loma", "Noto Sans Lao", "Lao UI",
            "Noto Sans Khmer", "Khmer UI", "Noto Sans Myanmar", "Myanmar Text",
            // Greek, Cyrillic and other alphabets, symbols, math
            "Noto Sans", "Noto Serif", "Noto Sans Symbols", "Noto Sans Symbols 2", "Noto Sans Math",
            "Cambria Math", "Segoe UI Historic", "FreeSerif", "Unifont");

    /** Scripts that need shaping or right-to-left ordering, which the renderers do not do. */
    private static final Set<Character.UnicodeScript> UNSHAPED_SCRIPTS = Set.of(
            Character.UnicodeScript.ARABIC, Character.UnicodeScript.HEBREW, Character.UnicodeScript.SYRIAC,
            Character.UnicodeScript.THAANA, Character.UnicodeScript.NKO, Character.UnicodeScript.DEVANAGARI,
            Character.UnicodeScript.BENGALI, Character.UnicodeScript.GURMUKHI, Character.UnicodeScript.GUJARATI,
            Character.UnicodeScript.ORIYA, Character.UnicodeScript.TAMIL, Character.UnicodeScript.TELUGU,
            Character.UnicodeScript.KANNADA, Character.UnicodeScript.MALAYALAM, Character.UnicodeScript.SINHALA,
            Character.UnicodeScript.TIBETAN, Character.UnicodeScript.MONGOLIAN);

    /** The open family Google Fonts serves for a script, used when no installed font draws a character. */
    private static final Map<Character.UnicodeScript, String> SCRIPT_DOWNLOADS = Map.ofEntries(
            Map.entry(Character.UnicodeScript.HAN, "Noto Sans SC"),
            Map.entry(Character.UnicodeScript.BOPOMOFO, "Noto Sans TC"),
            Map.entry(Character.UnicodeScript.HIRAGANA, "Noto Sans JP"),
            Map.entry(Character.UnicodeScript.KATAKANA, "Noto Sans JP"),
            Map.entry(Character.UnicodeScript.HANGUL, "Noto Sans KR"),
            Map.entry(Character.UnicodeScript.THAI, "Noto Sans Thai"),
            Map.entry(Character.UnicodeScript.LAO, "Noto Sans Lao"),
            Map.entry(Character.UnicodeScript.KHMER, "Noto Sans Khmer"),
            Map.entry(Character.UnicodeScript.MYANMAR, "Noto Sans Myanmar"),
            Map.entry(Character.UnicodeScript.GEORGIAN, "Noto Sans Georgian"),
            Map.entry(Character.UnicodeScript.ARMENIAN, "Noto Sans Armenian"),
            Map.entry(Character.UnicodeScript.ETHIOPIC, "Noto Sans Ethiopic"),
            Map.entry(Character.UnicodeScript.GREEK, "Noto Sans"),
            Map.entry(Character.UnicodeScript.CYRILLIC, "Noto Sans"),
            Map.entry(Character.UnicodeScript.COMMON, "Noto Sans Symbols 2"));

    private static final List<String> MONOSPACE_HINTS = List.of(
            "mono", "code", "courier", "consol", "console", "typewriter");
    private static final List<String> SERIF_HINTS = List.of(
            "serif", "times", "roman", "garamond", "book", "georgia", "cambria", "minion", "baskerville",
            "bodoni", "caslon", "didot", "palatino", "schoolbook", "antiqua", "century", "mincho", "song",
            "simsun", "batang", "mingliu", "kaiti", "fangsong", "playfair", "merriweather", "lora", "slab");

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
     * The faces that draw characters a text font has no glyph for, in the order they are tried: empty for a fixed
     * library. Only installed and bundled fonts are listed; their bytes are read when a character needs them.
     *
     * <p>Word falls back to Segoe UI Symbol for symbols such as ☐, ☒ and → that Cambria, Times New Roman or Calibri
     * lack, so an installed Segoe UI Symbol comes first; a server without Microsoft fonts uses the bundled DejaVu Sans.
     * Then come the fonts of other scripts (see {@link #GLYPH_FALLBACK_FAMILIES}). None is a text face, so the
     * Vietnamese check of {@link #resolve} does not apply.</p>
     */
    List<FontProgram> glyphFallbacks() {
        if (fixed) {
            return List.of();
        }

        List<FontProgram> faces = new ArrayList<>();

        for (String family : GLYPH_FALLBACK_FAMILIES) {
            FontFamilyFaces found = library.family(family);

            if (found == null && system != null) {
                found = system.get().family(family);
            }

            if (found != null && !faces.contains(found.face(false, false))) {
                faces.add(found.face(false, false));
            }
        }

        return faces;
    }

    /**
     * Whether a fallback font may draw {@code codePoint}: false for letters of scripts that need shaping or
     * right-to-left ordering, which would read wrongly drawn one by one from left to right.
     */
    static boolean fallbackDrawable(int codePoint) {
        try {
            return !UNSHAPED_SCRIPTS.contains(Character.UnicodeScript.of(codePoint));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** The first glyph fallback face, or null when there is none. */
    FontProgram glyphFallback() {
        List<FontProgram> faces = glyphFallbacks();

        return faces.isEmpty() ? null : faces.getFirst();
    }

    /**
     * An open font from Google Fonts that draws {@code codePoint} when no installed font does, such as Noto Sans SC for
     * Chinese on a server without Chinese fonts; null when downloads are off, Google cannot be reached, the script
     * needs shaping the renderers do not do, or the downloaded font still lacks it.
     */
    FontProgram downloadGlyphFallback(int codePoint) {
        if (fixed || google == null || clock.instant().isBefore(googleUnavailableUntil)) {
            return null;
        }

        if (!fallbackDrawable(codePoint)) {
            return null;
        }

        Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);

        if (!SCRIPT_DOWNLOADS.containsKey(script)) {
            return null;
        }

        FontFamilyFaces faces;

        try {
            faces = google.fetch(SCRIPT_DOWNLOADS.get(script));
        } catch (IOException | RuntimeException unavailable) {
            googleUnavailableUntil = clock.instant().plus(GOOGLE_RETRY_AFTER_FAILURE);
            return null;
        }

        if (faces == null) {
            return null;
        }

        FontProgram face = faces.face(false, false);

        try {
            return face.face().supportsCodePoint(codePoint) ? face : null;
        } catch (RuntimeException unreadable) {
            return null;
        }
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

        java.util.regex.Matcher foundry = VIETNAMESE_FOUNDRY.matcher(family.trim());

        if (foundry.matches()) {
            // "SVN-Poppins" not installed: Poppins itself draws the same letters.
            Resolution unprefixed = find(foundry.group(2), googleFailed);

            if (!unprefixed.family().equals(DEFAULT_FAMILY)) {
                return new Resolution(family, unprefixed.family(), unprefixed.faces(), Source.NEAREST);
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

    /**
     * A family is used only when its default face can be drawn and covers Vietnamese. Members of TrueType collections
     * count: they are extracted and embedded as standalone fonts.
     */
    private boolean usable(FontFamilyFaces faces) {
        if (faces == null) {
            return false;
        }

        FontProgram regular = faces.face(false, false);

        return regular.renderable() && coverage.computeIfAbsent(regular, FontLibrary::coversVietnamese);
    }

    private static boolean coversVietnamese(FontProgram face) {
        try {
            return face.face().supportsText(VIETNAMESE_PROBE);
        } catch (RuntimeException unreadable) {
            return false;
        }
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
