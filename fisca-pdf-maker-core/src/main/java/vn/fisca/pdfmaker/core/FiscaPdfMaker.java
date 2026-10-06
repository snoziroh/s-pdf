package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.exception.ResourceException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Entry point for callers that want a ready-to-use renderer.
 *
 * <p>Renderers returned here convert DOCX, XLSX and PPTX to PDF, are
 * immutable and may be shared between threads.</p>
 *
 * <p>Each font family a document names is looked up in this order: fonts
 * shipped with the library (Noto Sans, the metric-compatible Liberation
 * Serif/Sans/Mono and Carlito, plus any configured font directory), fonts
 * installed on the machine, then Google Fonts — downloaded once into a disk
 * cache. When none has the family, the nearest available family is drawn —
 * e.g. Liberation Serif for Times New Roman — and the result carries a
 * {@code *_FONT_SUBSTITUTED} warning.</p>
 *
 * <p>{@link #builder()} configures the lookup in code, e.g. to forbid network
 * access on a server. Without it, lookups can be tuned with system properties,
 * which also provide the builder's defaults:</p>
 * <ul>
 *   <li>{@code fisca.pdfmaker.fonts.system} — {@code false} ignores installed
 *   fonts (default {@code true})</li>
 *   <li>{@code fisca.pdfmaker.fonts.download} — {@code false} never contacts
 *   Google Fonts (default {@code true})</li>
 *   <li>{@code fisca.pdfmaker.fonts.bundled} — {@code false} leaves out the
 *   packaged metric-compatible families (default {@code true})</li>
 *   <li>{@code fisca.pdfmaker.fonts.cacheDir} — download cache (default
 *   {@code ~/.fisca-pdf-maker/fonts})</li>
 *   <li>{@code fisca.pdfmaker.fonts.dirs} — extra font directories searched
 *   before installed fonts, separated by the platform path separator</li>
 * </ul>
 *
 * <p>These properties are read when {@link #createRenderer()} is first
 * called in a JVM.</p>
 *
 * <pre>{@code
 * DocumentRenderer renderer = FiscaPdfMaker.createRenderer();
 * RenderResult result = renderer.render(
 *         RenderRequest.builder(InputDocument.of(bytes, "report.docx")).build());
 * }</pre>
 */
public final class FiscaPdfMaker {

    static final String SYSTEM_FONTS_PROPERTY = "fisca.pdfmaker.fonts.system";
    static final String DOWNLOAD_PROPERTY = "fisca.pdfmaker.fonts.download";
    static final String BUNDLED_FONTS_PROPERTY = "fisca.pdfmaker.fonts.bundled";
    static final String CACHE_DIRECTORY_PROPERTY = "fisca.pdfmaker.fonts.cacheDir";
    static final String FONT_DIRECTORIES_PROPERTY = "fisca.pdfmaker.fonts.dirs";

    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(15);

    private FiscaPdfMaker() {
    }

    /**
     * Returns the JVM-wide renderer configured by system properties, using
     * the Noto Sans faces packaged with the library as the default family.
     *
     * @return shared-safe document renderer
     * @throws ResourceException when the packaged fonts cannot be loaded
     */
    public static DocumentRenderer createRenderer()
            throws ResourceException {
        return new DefaultDocumentRenderer(
                SharedFonts.get(),
                OoxmlPackageGuard.DEFAULT_LIMITS
        );
    }

    /**
     * Creates a renderer whose library fonts come from a directory.
     *
     * <p>The directory must contain {@code NotoSans-Regular.ttf},
     * {@code NotoSans-Bold.ttf}, {@code NotoSans-Italic.ttf} and
     * {@code NotoSans-BoldItalic.ttf}, used as the default family. Every other
     * TrueType font in it is available to documents by family name and is
     * preferred over installed or downloaded fonts.</p>
     *
     * @param fontDirectory directory containing the fonts
     * @return shared-safe document renderer
     * @throws ResourceException when a font cannot be read
     */
    public static DocumentRenderer createRenderer(Path fontDirectory)
            throws ResourceException {
        Objects.requireNonNull(
                fontDirectory,
                "fontDirectory must not be null"
        );

        Builder settings = new Builder();

        try {
            return new DefaultDocumentRenderer(
                    settings.library(
                            NotoSansFontSet.fromDirectory(fontDirectory),
                            List.of(fontDirectory)
                    ),
                    OoxmlPackageGuard.DEFAULT_LIMITS
            );
        } catch (IOException | IllegalArgumentException exception) {
            throw new ResourceException(
                    "Could not load Noto Sans fonts from " + fontDirectory,
                    exception
            );
        }
    }

    /**
     * Starts configuring a renderer in code. Defaults come from the system
     * properties listed on this class.
     *
     * <pre>{@code
     * DocumentRenderer renderer = FiscaPdfMaker.builder()
     *         .downloadFonts(false)
     *         .fontDirectories(List.of(Path.of("/opt/fonts")))
     *         .build();
     * }</pre>
     *
     * @return new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /** Directories listed in {@value #FONT_DIRECTORIES_PROPERTY}, separated by the platform path separator. */
    static List<Path> configuredFontDirectories() {
        String configured = System.getProperty(FONT_DIRECTORIES_PROPERTY);

        if (configured == null || configured.isBlank()) {
            return List.of();
        }

        return Arrays.stream(configured.split(Pattern.quote(File.pathSeparator)))
                .map(String::strip)
                .filter(entry -> !entry.isEmpty())
                .map(Path::of)
                .toList();
    }

    private static boolean enabled(String property) {
        return Boolean.parseBoolean(System.getProperty(property, "true"));
    }

    private static Path defaultCacheDirectory() {
        String configured = System.getProperty(CACHE_DIRECTORY_PROPERTY);

        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }

        return Path.of(
                System.getProperty("user.home", "."),
                ".fisca-pdf-maker",
                "fonts"
        );
    }

    /**
     * Font lookup settings for a renderer.
     *
     * <p>Each {@link #build()} scans fonts afresh, so build a renderer once and
     * share it rather than building one per document.</p>
     */
    public static final class Builder {

        private List<Path> fontDirectories = configuredFontDirectories();
        private boolean systemFonts = enabled(SYSTEM_FONTS_PROPERTY);
        private boolean downloadFonts = enabled(DOWNLOAD_PROPERTY);
        private boolean bundledFonts = enabled(BUNDLED_FONTS_PROPERTY);
        private vn.fisca.pdf.backend.PdfBackendType backendType = PdfBackendFactory.DEFAULT_TYPE;
        private Path fontCacheDirectory = defaultCacheDirectory();

        /** Selects the PDF backend for DOCX and XLSX. PPTX still draws through its legacy PDFBox renderer. */
        public Builder backend(vn.fisca.pdf.backend.PdfBackendType type) {
            backendType = Objects.requireNonNull(type, "backend type");
            return this;
        }

        private Builder() {
        }

        /**
         * Replaces the extra font directories, searched before installed fonts.
         *
         * @param directories directories holding TrueType fonts; missing ones are ignored
         * @return this builder
         */
        public Builder fontDirectories(Collection<Path> directories) {
            Objects.requireNonNull(directories, "directories must not be null");
            directories.forEach(directory -> Objects.requireNonNull(directory, "directory must not be null"));
            this.fontDirectories = List.copyOf(directories);
            return this;
        }

        /**
         * @param enabled whether fonts installed on the machine are used
         * @return this builder
         */
        public Builder systemFonts(boolean enabled) {
            this.systemFonts = enabled;
            return this;
        }

        /**
         * @param enabled whether missing families may be downloaded from Google Fonts
         * @return this builder
         */
        public Builder downloadFonts(boolean enabled) {
            this.downloadFonts = enabled;
            return this;
        }

        /**
         * @param enabled whether the packaged Liberation and Carlito families are used
         * @return this builder
         */
        public Builder bundledFonts(boolean enabled) {
            this.bundledFonts = enabled;
            return this;
        }

        /**
         * @param directory where downloaded fonts are cached
         * @return this builder
         */
        public Builder fontCacheDirectory(Path directory) {
            this.fontCacheDirectory = Objects.requireNonNull(directory, "directory must not be null");
            return this;
        }

        /**
         * @return renderer that may be shared between threads
         * @throws ResourceException when the packaged fonts cannot be loaded
         */
        public DocumentRenderer build() throws ResourceException {
            return new DefaultDocumentRenderer(fonts(), OoxmlPackageGuard.DEFAULT_LIMITS, PdfBackendFactory.create(backendType));
        }

        FontLibrary fonts() throws ResourceException {
            try {
                return library(NotoSansFontSet.bundled(), fontDirectories);
            } catch (IOException exception) {
                throw new ResourceException("Could not load bundled Noto Sans fonts", exception);
            }
        }

        private FontLibrary library(NotoSansFontSet defaults, List<Path> directories) {
            FontCatalog libraryFonts = FontCatalog.scan(directories);

            if (bundledFonts) {
                libraryFonts.addBundledFonts();
            }

            return FontLibrary.chain(
                    defaults,
                    libraryFonts,
                    systemFonts
                            ? () -> FontCatalog.scan(FontLibrary.systemFontDirectories())
                            : null,
                    downloadFonts
                            ? new GoogleFontsDownloader(
                                    fontCacheDirectory,
                                    GoogleFontsDownloader.Http.system(DOWNLOAD_TIMEOUT),
                                    Clock.systemUTC()
                            )
                            : null,
                    Clock.systemUTC()
            );
        }
    }

    /** One library per JVM so the installed-font scan and caches are shared. */
    private static final class SharedFonts {

        private static volatile FontLibrary fonts;

        private SharedFonts() {
        }

        static FontLibrary get() throws ResourceException {
            FontLibrary loaded = fonts;

            if (loaded != null) {
                return loaded;
            }

            synchronized (SharedFonts.class) {
                if (fonts == null) {
                    fonts = new Builder().fonts();
                }

                return fonts;
            }
        }
    }
}
