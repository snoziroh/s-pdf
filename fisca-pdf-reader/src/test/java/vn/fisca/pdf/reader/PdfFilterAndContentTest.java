package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PdfFilterAndContentTest {

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static PdfReadDocument open(TestPdf pdf) {
        pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>").obj(2, "<< /Type /Pages /Kids [] /Count 0 >>");
        return PdfReader.open(pdf.classic("/Root 1 0 R"));
    }

    private static byte[] decode100(TestPdf pdf) {
        try (PdfReadDocument document = open(pdf)) {
            return document.decode((PdfStream) document.resolve(new PdfIndirectReference(100, 0)));
        }
    }

    @Test
    void asciiHexIgnoresWhiteSpaceAndPadsAnOddDigit() {
        assertThat(decode100(TestPdf.create().stream(100, "/Filter /ASCIIHexDecode", ascii("48 65 6c\n6C 6f 7>"))))
                .isEqualTo(new byte[]{'H', 'e', 'l', 'l', 'o', 0x70});
    }

    @Test
    void ascii85DecodesGroupsZAndAPartialTail() {
        byte[] expected = new byte[4 + 19];
        System.arraycopy(ascii("Hello, PDF filters!"), 0, expected, 4, 19);
        assertThat(decode100(TestPdf.create().stream(100, "/Filter /ASCII85Decode",
                ascii("<~z87cURD_*#-6q/;2Bl%m&EcWB~>")))).isEqualTo(expected);
    }

    @Test
    void lzwDecodesTheSpecificationExample() {
        byte[] encoded = {(byte) 0x80, 0x0B, 0x60, 0x50, 0x22, 0x0C, 0x0C, (byte) 0x85, 0x01};
        assertThat(decode100(TestPdf.create().stream(100, "/Filter /LZWDecode", encoded)))
                .isEqualTo(ascii("-----A---B"));
    }

    @Test
    void runLengthExpandsLiteralAndRepeatRuns() {
        byte[] encoded = {2, 'a', 'b', 'c', (byte) 254, 'x', (byte) 128};
        assertThat(decode100(TestPdf.create().stream(100, "/Filter /RunLengthDecode", encoded)))
                .isEqualTo(ascii("abcxxx"));
    }

    @Test
    void chainsDecodeInOrder() {
        String hexOfDeflate = toHex(TestPdf.deflate(ascii("BT /F1 12 Tf (Xin chao) Tj ET"))) + ">";
        assertThat(decode100(TestPdf.create().stream(100, "/Filter [/ASCIIHexDecode /FlateDecode]", ascii(hexOfDeflate))))
                .isEqualTo(ascii("BT /F1 12 Tf (Xin chao) Tj ET"));
    }

    @Test
    void partialDecodeStopsInFrontOfAnImageCodec() {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
        TestPdf pdf = TestPdf.create().stream(100, "/Filter [/ASCIIHexDecode /DCTDecode]", ascii(toHex(jpeg) + ">"));
        try (PdfReadDocument document = open(pdf)) {
            PdfPartialDecode partial = document.decodePartially(
                    (PdfStream) document.resolve(new PdfIndirectReference(100, 0)));
            assertThat(partial.data()).isEqualTo(jpeg);
            assertThat(partial.remainingFilters()).containsExactly("DCTDecode");
            assertThat(partial.complete()).isFalse();
        }
    }

    @Test
    void contentParserReadsOperatorsWithTheirOperands() {
        List<PdfContentOperation> ops = PdfContentParser.parseAll(ascii(
                "q 1 0 0 1 72 720 cm BT /F1 12 Tf 0 -14 Td [(A) -250 (B)] TJ (C) ' ET Q % comment\n"));
        assertThat(ops).extracting(PdfContentOperation::operator)
                .containsExactly("q", "cm", "BT", "Tf", "Td", "TJ", "'", "ET", "Q");
        assertThat(ops.get(1).operands()).hasSize(6);
        assertThat(ops.get(3).operands()).containsExactly(PdfName.of("F1"), PdfNumber.of(12));
        assertThat(ops.get(5).operands().get(0)).isInstanceOf(PdfArray.class);
        assertThat(((PdfString) ops.get(6).operands().get(0)).bytes()).isEqualTo(ascii("C"));
    }

    @Test
    void contentParserReadsInlineImagesWithBinaryData() {
        byte[] content = concat(ascii("q BI /W 2 /H 1 /BPC 8 /CS /G ID "), new byte[]{'E', 'I', 'x'},
                ascii(" EI Q 1 g"));
        List<PdfContentOperation> ops = PdfContentParser.parseAll(content);
        assertThat(ops).extracting(PdfContentOperation::operator).containsExactly("q", "BI", "Q", "g");
        PdfInlineImage image = ops.get(1).inlineImage();
        assertThat(image.dictionary().get("W")).isEqualTo(PdfNumber.of(2));
        assertThat(image.dictionary().get("CS")).isEqualTo(PdfName.of("G"));
        assertThat(image.data()).isEqualTo(new byte[]{'E', 'I', 'x'});
    }

    @Test
    void contentParserReportsWhereEachOperationEnds() {
        String text = "q BT /F1 12 Tf [(A) -250 (B)] TJ ET BI /W 1 /H 1 /BPC 8 /CS /G ID x EI Q";
        byte[] content = ascii(text);
        List<PdfContentOperation> ops = PdfContentParser.parseAll(content);
        assertThat(ops).extracting(PdfContentOperation::operator)
                .containsExactly("q", "BT", "Tf", "TJ", "ET", "BI", "Q");
        long previous = 0;
        StringBuilder rebuilt = new StringBuilder();
        for (PdfContentOperation op : ops) {
            rebuilt.append(text, (int) previous, (int) op.end());
            previous = op.end();
        }
        assertThat(rebuilt.toString()).isEqualTo(text);
        assertThat(text.substring(0, (int) ops.get(3).end())).endsWith("(B)] TJ");
        assertThat(text.substring(0, (int) ops.get(5).end())).endsWith("x EI");
        assertThat(new PdfContentOperation("q", List.of()).end()).isEqualTo(-1);
    }

    @Test
    void contentParserSkipsGarbageAndKeepsGoing() {
        PdfContentParser parser = new PdfContentParser(ascii("1 0 0 rg ] 1.2.3 } 0 0 10 10 re f"));
        List<String> operators = new java.util.ArrayList<>();
        for (PdfContentOperation op = parser.next(); op != null; op = parser.next()) {
            operators.add(op.operator());
        }
        assertThat(operators).containsExactly("rg", "re", "f");
        assertThat(parser.recoveredErrors()).isGreaterThanOrEqualTo(2);
    }

    private static String toHex(byte[] data) {
        StringBuilder out = new StringBuilder();
        for (byte b : data) {
            out.append(String.format("%02X", b & 0xFF));
        }
        return out.toString();
    }

    private static byte[] concat(byte[]... parts) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }
}
