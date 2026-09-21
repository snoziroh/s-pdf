package vn.fisca.pdfmaker.core;

import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.crypt.Encryptor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.DocumentSecurityException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D22: files a workflow user can upload by mistake or on purpose. Each one
 * must end in a library exception the caller can map to an HTTP status — never
 * an Error such as StackOverflowError, never a hang — or render normally.
 */
class OoxmlHostileInputE2eTest {

    /** An empty upload is refused before the renderer sees it: InputDocument's precondition. */
    @Test
    void emptyInputIsRejectedUpFront() {
        assertThatThrownBy(() -> InputDocument.of(new byte[0], "empty.docx"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }

    /**
     * An Office file saved with a password is not a ZIP package but an OLE2
     * container holding an EncryptedPackage stream; it must be reported as
     * protected rather than as an unknown format.
     */
    @Test
    void passwordProtectedDocumentIsReportedAsProtected() throws Exception {
        byte[] plain = docx();
        byte[] encrypted;

        try (POIFSFileSystem filesystem = new POIFSFileSystem()) {
            EncryptionInfo info = new EncryptionInfo(EncryptionMode.agile);
            Encryptor encryptor = info.getEncryptor();
            encryptor.confirmPassword("mat-khau");

            try (OutputStream stream = encryptor.getDataStream(filesystem)) {
                stream.write(plain);
            }

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            filesystem.writeFilesystem(bytes);
            encrypted = bytes.toByteArray();
        }

        assertThatThrownBy(() -> render(encrypted, "hop-dong.docx"))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("password");
    }

    /** The format comes from the package content, not the file name. */
    @Test
    void workbookNamedLikeADocumentRendersAsAWorkbook() throws Exception {
        byte[] workbook;

        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            book.createSheet("Bang").createRow(0).createCell(0).setCellValue("Bảng tính");
            book.write(bytes);
            workbook = bytes.toByteArray();
        }

        RenderResult result = render(workbook, "nham-duoi.docx");

        assertThat(result.metadata().inputFormat()).isEqualTo(DocumentFormat.XLSX);
    }

    /**
     * Elements nested a hundred thousand deep would overflow the stack of
     * every recursive walker over the document; the package is refused
     * before any of them runs.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void deeplyNestedXmlIsRefusedInsteadOfOverflowingTheStack() throws Exception {
        int depth = 100_000;
        String nested = "<w:smartTag w:uri=\"u\" w:element=\"e\">".repeat(depth)
                + "<w:r><w:t>sâu</w:t></w:r>"
                + "</w:smartTag>".repeat(depth);
        byte[] hostile = replaceDocumentBody(docx(), "<w:p>" + nested + "</w:p>");

        assertThatThrownBy(() -> render(hostile, "sau.docx"))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("nested");
    }

    /** The scanner counts real element levels only, across chunk boundaries. */
    @Test
    void nestingDepthIgnoresQuotesCommentsAndSelfClosingTags() {
        String xml = "<?xml version=\"1.0\"?><!-- a > b / c --><a x=\"1>2\" y='/>'><b/><c><d>t</d></c></a>";
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);

        // Deepest level is a/c/d = 3.
        assertThat(new OoxmlPackageGuard.NestingDepth().exceeded(bytes, bytes.length, 3)).isFalse();
        assertThat(new OoxmlPackageGuard.NestingDepth().exceeded(bytes, bytes.length, 2)).isTrue();

        OoxmlPackageGuard.NestingDepth chunked = new OoxmlPackageGuard.NestingDepth();
        boolean exceeded = false;

        for (byte value : bytes) {
            exceeded |= chunked.exceeded(new byte[]{value}, 1, 2);
        }

        assertThat(exceeded).isTrue();
    }

    /** Ordinary nesting — tables in tables in text boxes — stays well under the limit. */
    @Test
    void realisticNestingStillRenders() throws Exception {
        String cell = "<w:tc><w:p><w:r><w:t>ô</w:t></w:r></w:p></w:tc>";
        String table = "<w:tbl><w:tr>" + cell + "</w:tr></w:tbl>";

        for (int level = 0; level < 12; level++) {
            table = "<w:tbl><w:tr><w:tc>" + table + "<w:p/></w:tc></w:tr></w:tbl>";
        }

        byte[] nested = replaceDocumentBody(docx(), table + "<w:p/>");

        assertThat(render(nested, "long-bang.docx").metadata().pageCount()).isEqualTo(1);
    }

    private static RenderResult render(byte[] content, String fileName) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.createRenderer();
        return renderer.render(RenderRequest.builder(InputDocument.of(content, fileName)).build());
    }

    private static byte[] docx() throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("Hợp đồng");
            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** Replaces everything inside w:body of word/document.xml. */
    private static byte[] replaceDocumentBody(byte[] docx, String body) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();

        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry entry;

            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }

        String document = new String(entries.get("word/document.xml"), StandardCharsets.UTF_8);
        int start = document.indexOf("<w:body>") + "<w:body>".length();
        int end = document.indexOf("</w:body>");
        entries.put("word/document.xml",
                (document.substring(0, start) + body + document.substring(end)).getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }

        return bytes.toByteArray();
    }
}
