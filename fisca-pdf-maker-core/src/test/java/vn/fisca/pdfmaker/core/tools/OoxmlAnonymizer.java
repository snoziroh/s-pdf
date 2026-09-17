package vn.fisca.pdfmaker.core.tools;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Turns a real DOCX/XLSX/PPTX into a fixture that keeps its layout structure
 * but none of its content, so templates can be committed with an Office
 * reference PDF exported from the anonymized copy.
 *
 * <ul>
 *   <li>Every visible letter and digit is replaced by a random one of the same
 *   kind (ASCII, Vietnamese with diacritics, upper/lower case, digit); spaces
 *   and punctuation stay, so line lengths stay comparable.</li>
 *   <li>Placeholders {@code {{code}}} are kept verbatim, even when Word split
 *   one across several runs.</li>
 *   <li>Raster images become flat images of the same pixel size; external
 *   link targets become {@code https://example.invalid/}; document
 *   properties, authors and alt text are scrambled.</li>
 * </ul>
 *
 * <p>Run after {@code mvn test-compile}:
 * {@code java -cp fisca-pdf-maker-core/target/test-classes
 * vn.fisca.pdfmaker.core.tools.OoxmlAnonymizer input.docx output.docx}</p>
 */
public final class OoxmlAnonymizer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{[A-Za-z_][A-Za-z0-9_.]{0,127}}}");
    /** Text-bearing elements: WordprocessingML, DrawingML, SpreadsheetML shared/inline strings. */
    private static final Pattern TEXT_ELEMENT = Pattern.compile(
            "(<(w:t|w:delText|a:t|t)(?:\\s[^>]*)?>)([^<]*)(</\\2>)");
    /** Free-text document properties; dates, booleans, counts and ids stay valid. */
    private static final Pattern PROPERTY_TEXT = Pattern.compile(
            "(<(dc:title|dc:subject|dc:creator|dc:description|cp:keywords|cp:lastModifiedBy|cp:category"
                    + "|Company|Manager|vt:lpstr)>)([^<]*)(</\\2>)");
    private static final Pattern TEXT_ATTRIBUTE = Pattern.compile(
            "(\\s(?:descr|title|string|w:author|w:initials)=\")([^\"]*)(\")");
    private static final Pattern LEVEL_TEXT = Pattern.compile("(<w:lvlText\\s+w:val=\")([^\"]*)(\")");
    private static final Pattern EXCEL_HEADER_FOOTER = Pattern.compile(
            "(<(oddHeader|oddFooter|evenHeader|evenFooter|firstHeader|firstFooter)>)([^<]*)(</\\2>)");
    private static final Pattern EXTERNAL_TARGET = Pattern.compile(
            "Target=\"[^\"]*\"(\\s+TargetMode=\"External\")");
    /** Excel header codes (&P, &"Font,Bold", &12) and Word level placeholders (%1) survive. */
    private static final Pattern FORMAT_CODE = Pattern.compile("&\"[^\"]*\"|&\\d+|&[A-Za-z&]|%\\d");

    /** A cell's optional type and its {@code <v>} value, after an optional formula. */
    private static final Pattern CELL_VALUE = Pattern.compile(
            "<c\\b(?:[^>]*?\\st=\"(\\w+)\")?[^>]*>(?:<f[^>]*/>|<f[^>]*>[^<]*</f>)?<v>([^<]*)</v>");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#([xX][0-9A-Fa-f]+|[0-9]+);");

    private static final String LOWER_ASCII = "abcdefghijklmnopqrstuvwxyz";
    private static final String LOWER_VIETNAMESE =
            "ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ";

    private final Random random;

    OoxmlAnonymizer(long seed) {
        this.random = new Random(seed);
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("usage: OoxmlAnonymizer <input.docx|xlsx|pptx> <output>");
            System.exit(2);
        }

        byte[] input = Files.readAllBytes(Path.of(args[0]));
        Files.write(Path.of(args[1]), anonymize(input));
        System.out.println("anonymized " + args[0] + " -> " + args[1]);
    }

    /** Deterministic for the same input bytes. */
    public static byte[] anonymize(byte[] ooxml) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(ooxml);
        return new OoxmlAnonymizer(crc.getValue()).rewrite(ooxml);
    }

    private byte[] rewrite(byte[] ooxml) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(ooxml));
             ZipOutputStream out = new ZipOutputStream(output)) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                String name = entry.getName();
                byte[] content = in.readAllBytes();

                byte[] rewritten = rewriteEntry(name, content);
                ZipEntry target = new ZipEntry(name);
                target.setTime(entry.getTime());

                if (name.contains("/media/")) {
                    // A flat image deflates so well that POI's zip-bomb ratio check rejects the package.
                    CRC32 checksum = new CRC32();
                    checksum.update(rewritten);
                    target.setMethod(ZipEntry.STORED);
                    target.setSize(rewritten.length);
                    target.setCompressedSize(rewritten.length);
                    target.setCrc(checksum.getValue());
                }

                out.putNextEntry(target);
                out.write(rewritten);
                out.closeEntry();
            }
        }

        return output.toByteArray();
    }

    private byte[] rewriteEntry(String name, byte[] content) throws IOException {
        String lower = name.toLowerCase(Locale.ROOT);

        if (lower.matches("(word|xl|ppt)/media/.*\\.(png|jpe?g|gif|bmp)")) {
            return blankImage(content, lower.substring(lower.lastIndexOf('.') + 1));
        }

        if (lower.contains("/media/") || lower.contains("/embeddings/")) {
            System.err.println("warning: kept binary part that may contain content: " + name);
            return content;
        }

        if (lower.endsWith(".rels")) {
            return EXTERNAL_TARGET.matcher(text(content))
                    .replaceAll("Target=\"https://example.invalid/\"$1")
                    .getBytes(StandardCharsets.UTF_8);
        }

        if (!lower.endsWith(".xml") || lower.equals("[content_types].xml")) {
            return content;
        }

        String xml = text(content);

        if (lower.startsWith("customxml/")) {
            // SharePoint/bibliography schemas; Word rejects the package when they change.
            return content;
        }

        if (lower.startsWith("docprops/")) {
            xml = replaceGroup(xml, PROPERTY_TEXT, 3, this::scrambleEscaped);
        } else {
            xml = scrambleTextElements(xml);

            if (lower.startsWith("xl/worksheets/")) {
                xml = scrambleCellValues(xml);
            }

            xml = replaceAttribute(xml, TEXT_ATTRIBUTE);
            xml = replaceAttribute(xml, LEVEL_TEXT);
            xml = replaceGroup(xml, EXCEL_HEADER_FOOTER, 3, this::scrambleEscaped);
        }

        return xml.getBytes(StandardCharsets.UTF_8);
    }

    /** Scrambles all text elements of a part together so a placeholder split across runs is recognized. */
    private String scrambleTextElements(String xml) {
        Matcher matcher = TEXT_ELEMENT.matcher(xml);
        List<int[]> spans = new ArrayList<>();
        List<String> decoded = new ArrayList<>();
        StringBuilder joined = new StringBuilder();

        while (matcher.find()) {
            String value = unescape(matcher.group(3));
            spans.add(new int[] {matcher.start(3), matcher.end(3)});
            decoded.add(value);
            joined.append(value);
        }

        boolean[] keep = new boolean[joined.length()];
        Matcher placeholder = PLACEHOLDER.matcher(joined);

        while (placeholder.find()) {
            for (int index = placeholder.start(); index < placeholder.end(); index++) {
                keep[index] = true;
            }
        }

        StringBuilder result = new StringBuilder(xml.length());
        int copied = 0;
        int offset = 0;

        for (int node = 0; node < spans.size(); node++) {
            String value = decoded.get(node);
            StringBuilder scrambled = new StringBuilder(value.length());

            for (int index = 0; index < value.length(); index++) {
                char character = value.charAt(index);
                scrambled.append(keep[offset + index] ? character : scramble(character));
            }

            offset += value.length();
            result.append(xml, copied, spans.get(node)[0]).append(escape(scrambled.toString()));
            copied = spans.get(node)[1];
        }

        return result.append(xml, copied, xml.length()).toString();
    }

    /**
     * Scrambles numbers stored in cells, constants and cached formula results alike, keeping the digit
     * count, sign and decimal point. Shared-string indexes, booleans and errors are left alone.
     */
    private String scrambleCellValues(String xml) {
        Matcher matcher = CELL_VALUE.matcher(xml);
        StringBuilder result = new StringBuilder(xml.length());
        int copied = 0;

        while (matcher.find()) {
            String type = matcher.group(1);

            if (type != null && !type.equals("n") && !type.equals("str")) {
                continue;
            }

            StringBuilder value = new StringBuilder();
            boolean leading = true;

            for (char character : matcher.group(2).toCharArray()) {
                if (Character.isDigit(character)) {
                    value.append((char) ((leading ? '1' : '0') + random.nextInt(leading ? 9 : 10)));
                    leading = false;
                } else {
                    value.append(Character.isLetter(character) && type != null ? scramble(character) : character);
                }
            }

            result.append(xml, copied, matcher.start(2)).append(value);
            copied = matcher.end(2);
        }

        return result.append(xml, copied, xml.length()).toString();
    }

    private String replaceAttribute(String xml, Pattern pattern) {
        return replaceGroup(xml, pattern, 2, this::scrambleEscaped);
    }

    private static String replaceGroup(String xml, Pattern pattern, int group, Function<String, String> change) {
        Matcher matcher = pattern.matcher(xml);
        StringBuilder result = new StringBuilder(xml.length());
        int copied = 0;

        while (matcher.find()) {
            result.append(xml, copied, matcher.start(group)).append(change.apply(matcher.group(group)));
            copied = matcher.end(group);
        }

        return result.append(xml, copied, xml.length()).toString();
    }

    /** Scrambles escaped XML text, keeping placeholders and format codes. */
    private String scrambleEscaped(String escaped) {
        String value = unescape(escaped);
        boolean[] keep = new boolean[value.length()];

        for (Pattern pattern : new Pattern[] {PLACEHOLDER, FORMAT_CODE}) {
            Matcher matcher = pattern.matcher(value);

            while (matcher.find()) {
                for (int index = matcher.start(); index < matcher.end(); index++) {
                    keep[index] = true;
                }
            }
        }

        StringBuilder scrambled = new StringBuilder(value.length());

        for (int index = 0; index < value.length(); index++) {
            scrambled.append(keep[index] ? value.charAt(index) : scramble(value.charAt(index)));
        }

        return escape(scrambled.toString());
    }

    char scramble(char character) {
        if (Character.isDigit(character)) {
            return (char) ('0' + random.nextInt(10));
        }

        if (!Character.isLetter(character)) {
            return character;
        }

        boolean upper = Character.isUpperCase(character);
        String pool = character < 128 ? LOWER_ASCII : LOWER_VIETNAMESE;
        char replacement = pool.charAt(random.nextInt(pool.length()));

        return upper ? Character.toUpperCase(replacement) : replacement;
    }

    private static byte[] blankImage(byte[] content, String extension) throws IOException {
        int width = 64;
        int height = 64;
        BufferedImage original = null;

        try {
            original = ImageIO.read(new ByteArrayInputStream(content));
        } catch (IOException | RuntimeException unreadable) {
            // Keep the default size; the drawing extent in the document decides the layout anyway.
        }

        if (original != null) {
            width = original.getWidth();
            height = original.getHeight();
        }

        String format = extension.equals("jpg") ? "jpeg" : extension;
        BufferedImage blank = new BufferedImage(width, height,
                format.equals("png") || format.equals("gif") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = blank.createGraphics();
        graphics.setColor(new Color(0xD9, 0xD9, 0xD9));
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        if (!ImageIO.write(blank, format, bytes)) {
            throw new IOException("Cannot write image format " + format);
        }

        return bytes.toByteArray();
    }

    private static String text(byte[] content) {
        return new String(content, StandardCharsets.UTF_8);
    }

    private static String unescape(String value) {
        Matcher numeric = NUMERIC_ENTITY.matcher(value);
        StringBuilder decoded = new StringBuilder();

        while (numeric.find()) {
            String code = numeric.group(1);
            int codePoint = code.startsWith("x") || code.startsWith("X")
                    ? Integer.parseInt(code.substring(1), 16)
                    : Integer.parseInt(code);
            numeric.appendReplacement(decoded, Matcher.quoteReplacement(Character.toString(codePoint)));
        }

        numeric.appendTail(decoded);

        return decoded.toString().replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
