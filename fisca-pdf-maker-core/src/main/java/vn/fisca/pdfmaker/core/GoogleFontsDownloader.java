package vn.fisca.pdfmaker.core;

import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads open-licensed families from Google Fonts into a disk cache.
 *
 * <p>The CSS API answers clients it does not recognise as browsers with
 * TrueType URLs, which PDFBox can embed. Only files under
 * {@code fonts.gstatic.com/s/} are accepted: that path serves the open font
 * catalogue, while other paths serve fonts licensed only for Google's own
 * products (for example Calibri subsets without Vietnamese glyphs).</p>
 *
 * <p>Families Google does not have are remembered on disk for
 * {@link #MISSING_RETRY_AFTER} so repeated renders do not query again.</p>
 */
final class GoogleFontsDownloader {

    static final Duration MISSING_RETRY_AFTER = Duration.ofDays(30);

    private static final String CSS_ENDPOINT = "https://fonts.googleapis.com/css2?family=";
    private static final String STYLES = ":ital,wght@0,400;0,700;1,400;1,700";
    private static final String OPEN_FONT_PREFIX = "https://fonts.gstatic.com/s/";
    private static final String[] SLOT_FILES = {"regular.ttf", "bold.ttf", "italic.ttf", "bold-italic.ttf"};
    private static final String COMPLETE_MARKER = "family.txt";
    private static final int MAX_CSS_BYTES = 256 * 1024;
    private static final int MAX_FONT_BYTES = 32 * 1024 * 1024;
    private static final Pattern FAMILY_NAME = Pattern.compile("[\\p{L}\\p{N} .&'-]{1,80}");
    private static final Pattern FONT_FACE = Pattern.compile("@font-face\\s*\\{([^}]*)}");
    private static final Pattern CSS_FAMILY = Pattern.compile("font-family:\\s*'([^']+)'");
    private static final Pattern CSS_STYLE = Pattern.compile("font-style:\\s*(normal|italic)");
    private static final Pattern CSS_WEIGHT = Pattern.compile("font-weight:\\s*(\\d+)");
    private static final Pattern CSS_SOURCE = Pattern.compile(
            "src:\\s*url\\(([^)\\s]+)\\)\\s*format\\('truetype'\\)");

    private final Path cacheDirectory;
    private final Http http;
    private final Clock clock;

    GoogleFontsDownloader(Path cacheDirectory, Http http, Clock clock) {
        this.cacheDirectory = Objects.requireNonNull(cacheDirectory, "cacheDirectory must not be null")
                .resolve("google");
        this.http = Objects.requireNonNull(http, "http must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Returns the cached or freshly downloaded family, or null when Google
     * Fonts has no open-licensed family of that name.
     *
     * @throws IOException when Google Fonts cannot be reached; nothing is cached
     */
    synchronized FontFamilyFaces fetch(String family) throws IOException {
        String name = family.trim().replaceAll("\\s+", " ");

        if (!FAMILY_NAME.matcher(name).matches()) {
            return null;
        }

        Path directory = cacheDirectory.resolve(slug(name));
        FontFamilyFaces cached = readCached(directory, name);

        if (cached != null) {
            return cached;
        }

        Path missing = cacheDirectory.resolve(slug(name) + ".missing");

        if (Files.isRegularFile(missing) && Files.getLastModifiedTime(missing).toInstant()
                .plus(MISSING_RETRY_AFTER).isAfter(clock.instant())) {
            return null;
        }

        String[] urls = fontUrls(name);

        if (urls == null) {
            markMissing(missing);
            return null;
        }

        Files.createDirectories(directory);

        for (int slot = 0; slot < SLOT_FILES.length; slot++) {
            if (urls[slot] == null) {
                continue;
            }

            Response response = http.get(URI.create(urls[slot]), MAX_FONT_BYTES);

            if (response.status() != 200) {
                throw new IOException("Google Fonts returned HTTP " + response.status() + " for " + urls[slot]);
            }

            if (!isTrueType(response.body())) {
                // Nothing usable for this slot; the family keeps its other faces.
                continue;
            }

            writeAtomically(directory.resolve(SLOT_FILES[slot]), response.body());
        }

        FontFamilyFaces faces = facesIn(directory, name);

        if (faces == null) {
            markMissing(missing);
            return null;
        }

        writeAtomically(directory.resolve(COMPLETE_MARKER), name.getBytes(StandardCharsets.UTF_8));
        Files.deleteIfExists(missing);

        return faces;
    }

    /** TrueType URLs per slot, or null when Google has no such open family. */
    private String[] fontUrls(String name) throws IOException {
        String css = css(name);

        if (css == null) {
            String titleCase = titleCase(name);

            if (!titleCase.equals(name)) {
                css = css(titleCase);
            }
        }

        if (css == null) {
            return null;
        }

        String[] urls = new String[SLOT_FILES.length];
        int[] distance = new int[SLOT_FILES.length];
        boolean any = false;
        Matcher face = FONT_FACE.matcher(css);

        while (face.find()) {
            String block = face.group(1);
            Matcher family = CSS_FAMILY.matcher(block);
            Matcher style = CSS_STYLE.matcher(block);
            Matcher weight = CSS_WEIGHT.matcher(block);
            Matcher source = CSS_SOURCE.matcher(block);

            if (!family.find() || !family.group(1).equalsIgnoreCase(name)
                    || !source.find() || !source.group(1).startsWith(OPEN_FONT_PREFIX)) {
                continue;
            }

            boolean italic = style.find() && style.group(1).equals("italic");
            int value = weight.find() ? Integer.parseInt(weight.group(1)) : 400;
            boolean bold = value >= 600;
            int slot = (bold ? 1 : 0) + (italic ? 2 : 0);
            int gap = Math.abs(value - (bold ? 700 : 400));

            if (urls[slot] == null || gap < distance[slot]) {
                urls[slot] = source.group(1);
                distance[slot] = gap;
                any = true;
            }
        }

        return any ? urls : null;
    }

    private String css(String name) throws IOException {
        String family = URLEncoder.encode(name, StandardCharsets.UTF_8);
        Response response = http.get(URI.create(CSS_ENDPOINT + family + STYLES), MAX_CSS_BYTES);

        if (response.status() == 400 || response.status() == 404) {
            // Families without weight 700 or italics can reject the style list.
            response = http.get(URI.create(CSS_ENDPOINT + family), MAX_CSS_BYTES);
        }

        if (response.status() == 400 || response.status() == 404) {
            return null;
        }

        if (response.status() != 200) {
            throw new IOException("Google Fonts returned HTTP " + response.status() + " for " + name);
        }

        return new String(response.body(), StandardCharsets.UTF_8);
    }

    private static FontFamilyFaces readCached(Path directory, String name) {
        return Files.isRegularFile(directory.resolve(COMPLETE_MARKER)) ? facesIn(directory, name) : null;
    }

    private static FontFamilyFaces facesIn(Path directory, String name) {
        FontProgram[] faces = new FontProgram[SLOT_FILES.length];

        for (int slot = 0; slot < SLOT_FILES.length; slot++) {
            Path file = directory.resolve(SLOT_FILES[slot]);

            if (Files.isRegularFile(file)) {
                boolean bold = (slot & 1) != 0;
                faces[slot] = FontProgram.ofFile(name, bold, (slot & 2) != 0, bold ? 700 : 400, file);
            }
        }

        return FontFamilyFaces.of(faces[0], faces[1], faces[2], faces[3]);
    }

    private static boolean isTrueType(byte[] bytes) {
        try (TrueTypeFont font = new TTFParser(true).parse(new RandomAccessReadBuffer(bytes))) {
            return font.getTableMap().containsKey("glyf") && font.getUnicodeCmapLookup(false) != null;
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    private void markMissing(Path missing) throws IOException {
        Files.createDirectories(missing.getParent());
        writeAtomically(missing, new byte[0]);
        Files.setLastModifiedTime(missing, FileTime.from(clock.instant()));
    }

    private static void writeAtomically(Path target, byte[] bytes) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");

        try {
            Files.write(temporary, bytes);

            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static String slug(String family) {
        StringBuilder slug = new StringBuilder();

        for (int codePoint : family.toLowerCase(Locale.ROOT).codePoints().toArray()) {
            if ((codePoint >= 'a' && codePoint <= 'z') || (codePoint >= '0' && codePoint <= '9')) {
                slug.appendCodePoint(codePoint);
            } else if (Character.isLetterOrDigit(codePoint)) {
                slug.append(String.format("u%04x", codePoint));
            } else if (!slug.isEmpty() && slug.charAt(slug.length() - 1) != '-') {
                slug.append('-');
            }
        }

        return slug.isEmpty() ? "font" : slug.toString();
    }

    private static String titleCase(String name) {
        StringBuilder result = new StringBuilder(name.length());
        boolean start = true;

        for (char character : name.toCharArray()) {
            result.append(start ? Character.toUpperCase(character) : character);
            start = character == ' ' || character == '-';
        }

        return result.toString();
    }

    /** HTTP GET abstraction so tests never reach the network. */
    interface Http {

        /**
         * @param maxBytes largest accepted body; larger responses fail
         */
        Response get(URI uri, int maxBytes) throws IOException;

        static Http system(Duration timeout) {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(timeout)
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();

            return (uri, maxBytes) -> {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(timeout)
                        // A non-browser agent makes the CSS API serve TrueType instead of WOFF2.
                        .header("User-Agent", "Fisca-PDF-Maker")
                        .GET()
                        .build();

                try {
                    HttpResponse<InputStream> response = client.send(
                            request, HttpResponse.BodyHandlers.ofInputStream());

                    try (InputStream body = response.body()) {
                        byte[] bytes = body.readNBytes(maxBytes + 1);

                        if (bytes.length > maxBytes) {
                            throw new IOException("Response from " + uri + " exceeds " + maxBytes + " bytes");
                        }

                        return new Response(response.statusCode(), bytes);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while downloading " + uri, interrupted);
                }
            };
        }
    }

    record Response(int status, byte[] body) {
    }
}
