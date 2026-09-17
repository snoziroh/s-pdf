package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.exception.ResourceException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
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
 * shipped with the library (Noto Sans, plus any font directory given to
 * {@link #createRenderer(Path)}), fonts installed on the machine, then Google
 * Fonts — downloaded once into a disk cache. When none has the family, the
 * nearest available family is drawn and the result carries a
 * {@code *_FONT_SUBSTITUTED} warning. Lookups can be tuned with system
 * properties:</p>
 * <ul>
 *   <li>{@code fisca.pdfmaker.fonts.system} — {@code false} ignores installed
 *   fonts (default {@code true})</li>
 *   <li>{@code fisca.pdfmaker.fonts.download} — {@code false} never contacts
 *   Google Fonts (default {@code true})</li>
 *   <li>{@code fisca.pdfmaker.fonts.cacheDir} — download cache (default
 *   {@code ~/.fisca-pdf-maker/fonts})</li>
 *   <li>{@code fisca.pdfmaker.fonts.dirs} — extra font directories searched
 *   before installed fonts, separated by the platform path separator. Use it
 *   on servers without internet access, e.g. with the Liberation, Carlito and
 *   Caladea fonts that stand in for Times New Roman, Arial, Calibri and
 *   Cambria with identical metrics</li>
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
    static final String CACHE_DIRECTORY_PROPERTY = "fisca.pdfmaker.fonts.cacheDir";
    static final String FONT_DIRECTORIES_PROPERTY = "fisca.pdfmaker.fonts.dirs";

    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(15);

    private FiscaPdfMaker() {
    }

    /**
     * Creates a renderer using the Noto Sans faces packaged with the library
     * as the default family.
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

        try {
            return new DefaultDocumentRenderer(
                    library(
                            NotoSansFontSet.fromDirectory(fontDirectory),
                            FontCatalog.scan(List.of(fontDirectory))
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

    private static FontLibrary library(
            NotoSansFontSet defaults,
            FontCatalog libraryFonts
    ) {
        boolean systemFonts = Boolean.parseBoolean(
                System.getProperty(SYSTEM_FONTS_PROPERTY, "true")
        );
        boolean download = Boolean.parseBoolean(
                System.getProperty(DOWNLOAD_PROPERTY, "true")
        );

        return FontLibrary.chain(
                defaults,
                libraryFonts,
                systemFonts
                        ? () -> FontCatalog.scan(FontLibrary.systemFontDirectories())
                        : null,
                download
                        ? new GoogleFontsDownloader(
                                cacheDirectory(),
                                GoogleFontsDownloader.Http.system(DOWNLOAD_TIMEOUT),
                                Clock.systemUTC()
                        )
                        : null,
                Clock.systemUTC()
        );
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

    private static Path cacheDirectory() {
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
                    try {
                        fonts = library(
                                NotoSansFontSet.bundled(),
                                FontCatalog.scan(configuredFontDirectories())
                        );
                    } catch (IOException exception) {
                        throw new ResourceException(
                                "Could not load bundled Noto Sans fonts",
                                exception
                        );
                    }
                }

                return fonts;
            }
        }
    }
}
