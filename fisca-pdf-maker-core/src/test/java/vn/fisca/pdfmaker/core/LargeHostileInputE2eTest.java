package vn.fisca.pdfmaker.core;

import org.apache.poi.util.Units;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.DocumentSecurityException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;
import org.apache.poi.xwpf.usermodel.XWPFTable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D22: large and hostile uploads under the production profile of
 * DECISION-012..014 - four renders of the same file at once in a JVM whose heap
 * is the 512 MB set aside for rendering, with the production RenderOptions.
 * Each file must render, or end in a library exception the workflow maps to
 * an HTTP status, well inside the timeout; never an OutOfMemoryError that
 * takes the node down.
 */
class LargeHostileInputE2eTest {

    private static final int RENDER_HEAP_MB = 512;
    private static final int PARALLELISM = 4;
    private static final long INPUT_LIMIT = RenderResourceProfile.productionOptions().maxInputBytes().orElseThrow();
    private static final long XML_LIMIT = RenderResourceProfile.productionOptions().maxXmlBytes().orElseThrow();

    @TempDir
    Path directory;

    /**
     * Before D22 the stray cell (3 KB) and the picture bomb (5 KB) each ran
     * a single render out of 512 MB, and the streamed workbook was refused
     * as unreadable.
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void hostileFilesEndInLibraryExceptionsUnderTheProductionProfile() throws Exception {
        List<Path> files = List.of(
                write("stray-cell.xlsx", strayCellWorkbook()),
                write("picture-bomb.docx", docxWithPictures(List.of(blankPng(20_000, 20_000, true)))),
                write("picture-at-limit.docx", docxWithPictures(List.of(blankPng(4096, 4096, true)))),
                write("streamed.xlsx", streamedWorkbook(2_000)),
                write("photo.docx", docxWithPictures(List.of(noisePng(1500, 1000, true, new Random(22)))))
        );

        List<RenderResourceProfile.Outcome> outcomes =
                RenderResourceProfile.outcomes(RENDER_HEAP_MB, files, PARALLELISM);

        assertThat(outcomes).extracting(RenderResourceProfile.Outcome::outcome).containsExactly(
                "RenderLimitExceededException:PAGES",
                "DocumentSecurityException",
                "pages:1",
                "pages:80",
                "pages:1"
        );
        // Far inside the 60 s timeout even with four renders sharing the CPU.
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.maxMs()).isLessThan(20_000));
    }

    /**
     * The files that used to run four renders out of 512 MB are refused
     * before parsing, and the largest files the XML and page limits let
     * through still render four at a time (DECISION-013).
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void filesAtTheXmlAndPageLimitsFitFourRendersInTheRenderHeap() throws Exception {
        byte[] text = longDocument(16_000);
        byte[] table = tableDocument(7_800);
        byte[] workbook = streamedWorkbook(4_900);

        for (byte[] file : List.of(text, table, workbook)) {
            assertThat(xmlBytes(file)).isBetween(XML_LIMIT * 3 / 4, XML_LIMIT);
        }

        List<Path> files = List.of(
                write("text-at-limit.docx", text),
                write("table-at-limit.docx", table),
                write("workbook-at-limit.xlsx", workbook),
                write("long.docx", longDocument(60_000)),
                write("dense.xlsx", streamedWorkbook(20_000))
        );

        List<RenderResourceProfile.Outcome> outcomes =
                RenderResourceProfile.outcomes(RENDER_HEAP_MB, files, PARALLELISM);

        assertThat(outcomes).extracting(RenderResourceProfile.Outcome::outcome).containsExactly(
                "RenderLimitExceededException:PAGES",
                "pages:166",
                "pages:196",
                "RenderLimitExceededException:XML_BYTES",
                "RenderLimitExceededException:XML_BYTES"
        );
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.maxMs()).isLessThan(30_000));
    }

    /**
     * DECISION-014 keeps four image-heavy renders inside the 512 MB render
     * heap by accepting the largest measured file below 15 MiB and refusing
     * the next one at the input guard, before POI parses and copies its images.
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void imageHeavyDocumentsAreBoundedByTheProductionInputLimit() throws Exception {
        Random random = new Random(22);
        List<byte[]> photos = new java.util.ArrayList<>();

        for (int index = 0; index < 4; index++) {
            photos.add(noisePng(1500, 1000, index == 0, random));
        }

        byte[] belowLimit = docxWithPictures(photos.subList(0, 3));
        byte[] aboveLimit = docxWithPictures(photos);
        assertThat((long) belowLimit.length).isBetween(14_000_000L, INPUT_LIMIT);
        assertThat((long) aboveLimit.length).isGreaterThan(INPUT_LIMIT);

        List<RenderResourceProfile.Outcome> outcomes = RenderResourceProfile.outcomes(
                RENDER_HEAP_MB,
                List.of(write("photos-below-15mb.docx", belowLimit), write("photos-above-15mb.docx", aboveLimit)),
                PARALLELISM);

        assertThat(outcomes.get(0).outcome()).startsWith("pages:");
        assertThat(outcomes.get(1).outcome()).isEqualTo("RenderLimitExceededException:INPUT_BYTES");
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.maxMs()).isLessThan(30_000));
    }

    @Test
    void xmlLimitIsCheckedBeforeParsing() throws Exception {
        byte[] document = longDocument(1_000);
        long xml = xmlBytes(document);

        assertThatThrownBy(() -> RenderResourceProfile.productionRenderer().render(
                RenderRequest.builder(InputDocument.of(document, "dai.docx"))
                        .options(vn.fisca.pdfmaker.api.RenderOptions.builder().maxXmlBytes(xml - 1).build())
                        .build()))
                .isInstanceOfSatisfying(RenderLimitExceededException.class, exceeded ->
                        assertThat(exceeded.limit()).isEqualTo(RenderLimitExceededException.Limit.XML_BYTES));

        RenderResult allowed = RenderResourceProfile.productionRenderer().render(
                RenderRequest.builder(InputDocument.of(document, "dai.docx"))
                        .options(vn.fisca.pdfmaker.api.RenderOptions.builder().maxXmlBytes(xml).build())
                        .build());
        assertThat(allowed.metadata().pageCount()).isPositive();
        assertThatThrownBy(() -> vn.fisca.pdfmaker.api.RenderOptions.builder().maxXmlBytes(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Inflated size of the XML parts, as the package guard counts it. */
    static long xmlBytes(byte[] content) throws IOException {
        long total = 0;

        try (var zip = OoxmlPackageGuard.zipReader(content)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName().toLowerCase(java.util.Locale.ROOT);

                if (name.endsWith(".xml") || name.endsWith(".rels")) {
                    total += zip.readAllBytes().length;
                }
            }
        }

        return total;
    }

    /** SXSSF writes Zip64 data descriptors, which java.util.zip.ZipInputStream misreads. */
    @Test
    void streamedWorkbookIsDetectedAndRendered() throws Exception {
        byte[] workbook = streamedWorkbook(100);

        assertThat(new OoxmlFormatDetector().detect(workbook)).isEqualTo(DocumentFormat.XLSX);

        RenderResult result = RenderResourceProfile.productionRenderer().render(
                RenderRequest.builder(InputDocument.of(workbook, "bao-cao.xlsx"))
                        .options(RenderResourceProfile.productionOptions())
                        .build());

        assertThat(result.metadata().pageCount()).isEqualTo(4);
    }

    @Test
    void pictureBombIsRefusedBeforeDecoding() throws Exception {
        byte[] bomb = docxWithPictures(List.of(blankPng(8_000, 8_000, false)));

        assertThatThrownBy(() -> RenderResourceProfile.productionRenderer().render(
                RenderRequest.builder(InputDocument.of(bomb, "anh.docx")).build()))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("64000000 pixels");
    }

    @Test
    void readsPictureDimensionsFromPngGifAndBmpHeaders() throws Exception {
        byte[] png = blankPng(300, 200, false);
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 0x2C, 0x01, (byte) 0xC8, 0x00};
        byte[] bmp = new byte[26];
        bmp[0] = 'B';
        bmp[1] = 'M';
        bmp[18] = 0x2C;
        bmp[19] = 0x01;
        // Negative height: a top-down bitmap.
        bmp[22] = 0x38;
        bmp[23] = (byte) 0xFF;
        bmp[24] = (byte) 0xFF;
        bmp[25] = (byte) 0xFF;

        assertThat(OoxmlPackageGuard.pictureDimensions(png, 32)).isEqualTo(60_000);
        assertThat(OoxmlPackageGuard.pictureDimensions(gif, gif.length)).isEqualTo(60_000);
        assertThat(OoxmlPackageGuard.pictureDimensions(bmp, bmp.length)).isEqualTo(60_000);
        assertThat(OoxmlPackageGuard.pictureDimensions(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, 3))
                .isZero();
    }

    private Path write(String name, byte[] content) throws IOException {
        return Files.write(directory.resolve(name), content);
    }

    /** Noise, which PNG cannot compress: the size of a scanned photo. */
    static byte[] noisePng(int width, int height, boolean alpha, Random random) throws IOException {
        BufferedImage image = new BufferedImage(width, height,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, alpha ? random.nextInt() | 0x80000000 : random.nextInt());
            }
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    /**
     * An 8-bit PNG of {@code width} x {@code height} zero pixels: kilobytes
     * on disk that decode to width x height x 4 bytes.
     */
    static byte[] blankPng(int width, int height, boolean alpha) throws IOException {
        int channels = alpha ? 4 : 3;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});

        ByteArrayOutputStream header = new ByteArrayOutputStream();
        DataOutputStream ihdr = new DataOutputStream(header);
        ihdr.writeInt(width);
        ihdr.writeInt(height);
        ihdr.writeByte(8);
        ihdr.writeByte(alpha ? 6 : 2);
        ihdr.writeByte(0);
        ihdr.writeByte(0);
        ihdr.writeByte(0);
        chunk(out, "IHDR", header.toByteArray());

        ByteArrayOutputStream data = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);

        try (DeflaterOutputStream deflated = new DeflaterOutputStream(data, deflater, 65_536)) {
            byte[] row = new byte[1 + width * channels];

            for (int y = 0; y < height; y++) {
                deflated.write(row);
            }
        } finally {
            deflater.end();
        }

        chunk(out, "IDAT", data.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return bytes.toByteArray();
    }

    private static void chunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeInt(data.length);
        out.write(name);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }

    /** One picture per paragraph, 450 pt wide; the drawing extent is set, so nothing decodes to size it. */
    static byte[] docxWithPictures(List<byte[]> pictures) throws Exception {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("Ảnh chụp hồ sơ");

            for (int index = 0; index < pictures.size(); index++) {
                byte[] picture = pictures.get(index);
                // PNG IHDR: width and height, big-endian, at bytes 16 and 20.
                int pixelsWide = ((picture[16] & 0xFF) << 24) | ((picture[17] & 0xFF) << 16)
                        | ((picture[18] & 0xFF) << 8) | (picture[19] & 0xFF);
                int pixelsHigh = ((picture[20] & 0xFF) << 24) | ((picture[21] & 0xFF) << 16)
                        | ((picture[22] & 0xFF) << 8) | (picture[23] & 0xFF);
                double widthPt = 450;
                double heightPt = widthPt * pixelsHigh / pixelsWide;
                XWPFRun run = document.createParagraph().createRun();
                run.addPicture(new ByteArrayInputStream(picture), Document.PICTURE_TYPE_PNG,
                        "anh-" + index + ".png", Units.toEMU(widthPt), Units.toEMU(Math.min(heightPt, 600)));
            }

            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    static byte[] longDocument(int paragraphs) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            for (int index = 0; index < paragraphs; index++) {
                document.createParagraph().createRun()
                        .setText("Điều " + index + ". Bên A và bên B thống nhất các điều khoản của hợp đồng này.");
            }

            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** A four-column table of {@code rows} rows, the shape of a price list or an appendix. */
    static byte[] tableDocument(int rows) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XWPFTable table = document.createTable(rows, 4);

            for (int row = 0; row < rows; row++) {
                for (int column = 0; column < 4; column++) {
                    table.getRow(row).getCell(column).setText(column == 0 ? "Mục " + row : "Giá trị " + column);
                }
            }

            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** Random numbers ten to a row, written by POI's streaming SXSSF as report generators do. */
    static byte[] streamedWorkbook(int rows) throws IOException {
        Random random = new Random(22);

        try (SXSSFWorkbook book = new SXSSFWorkbook(100); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Du lieu");

            for (int index = 0; index < rows; index++) {
                var row = sheet.createRow(index);

                for (int column = 0; column < 10; column++) {
                    row.createCell(column).setCellValue(random.nextInt(1_000_000_000) / 100.0);
                }
            }

            book.write(bytes);
            book.dispose();
            return bytes.toByteArray();
        }
    }

    /** A streamed workbook with as many rows as fit in about {@code targetBytes}. */
    static byte[] streamedWorkbookOfSize(long targetBytes) throws IOException {
        int sampleRows = 20_000;
        long sampleSize = streamedWorkbook(sampleRows).length;
        return streamedWorkbook((int) Math.min(1_048_000, sampleRows * (targetBytes / (double) sampleSize) * 0.97));
    }

    /** One cell in A1 and one in the last cell of the sheet, XFD1048576. */
    static byte[] strayCellWorkbook() throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Mau");
            sheet.createRow(0).createCell(0).setCellValue("Mẫu hợp đồng");
            sheet.createRow(1_048_575).createCell(16_383).setCellValue("lạc");
            book.write(bytes);
            return bytes.toByteArray();
        }
    }
}
