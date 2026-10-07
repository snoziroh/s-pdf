package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfStream;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfStreamTest {

    private static final PdfReadLimits DEFAULTS = PdfReadLimits.defaults();

    /** Opens a one-page document that also holds {@code pdf}'s object 100 and decodes that object. */
    private static byte[] decode100(TestPdf pdf) {
        return decode100(pdf, DEFAULTS);
    }

    private static byte[] decode100(TestPdf pdf, PdfReadLimits limits) {
        pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>").obj(2, "<< /Type /Pages /Kids [] /Count 0 >>");
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R"), limits)) {
            return document.decode((PdfStream) document.resolve(new PdfIndirectReference(100, 0)));
        }
    }

    private static byte[] text(String value) {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    void unfilteredStreamIsReturnedAsStored() {
        assertThat(decode100(TestPdf.create().stream(100, "", text("raw bytes")))).isEqualTo(text("raw bytes"));
    }

    @Test
    void flateDecodeRoundTrips() {
        byte[] plain = "BT /F1 12 Tf (Hello) Tj ET\n".repeat(200).getBytes(StandardCharsets.ISO_8859_1);
        assertThat(decode100(TestPdf.create().flateStream(100, "", plain))).isEqualTo(plain);
    }

    @Test
    void filterArrayWithFlateAndMatchingDecodeParms() {
        byte[] plain = text("0 0 100 100 re f");
        TestPdf pdf = TestPdf.create().stream(100, "/Filter [/FlateDecode] /DecodeParms [<< /Predictor 1 >>]", TestPdf.deflate(plain));
        assertThat(decode100(pdf)).isEqualTo(plain);
    }

    @Test
    void filterObjectsMayBeIndirect() {
        byte[] plain = text("indirect filter");
        TestPdf pdf = TestPdf.create().obj(101, "/FlateDecode").obj(102, "<< /Predictor 1 >>")
                .stream(100, "/Filter 101 0 R /DecodeParms 102 0 R", TestPdf.deflate(plain));
        assertThat(decode100(pdf)).isEqualTo(plain);
    }

    @Test
    void indirectLengthIsResolved() {
        TestPdf pdf = TestPdf.create().obj(100, "<< /Length 101 0 R >>\nstream\nHELLO\nendstream").obj(101, "5");
        assertThat(decode100(pdf)).isEqualTo(text("HELLO"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\r\n", "\n", "\r"})
    void everyEndOfLineAfterStreamKeywordIsAccepted(String eol) {
        TestPdf pdf = TestPdf.create().obj(100, "<< /Length 5 >>\nstream" + eol + "HELLO\nendstream");
        assertThat(decode100(pdf)).isEqualTo(text("HELLO"));
    }

    @Test
    void streamKeywordWithoutEndOfLineIsMalformed() {
        TestPdf pdf = TestPdf.create().obj(100, "<< /Length 5 >>\nstream HELLO\nendstream");
        assertThatThrownBy(() -> decode100(pdf)).isInstanceOf(MalformedPdfException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3", "9", "-1", "99999999999", "9223372036854775807", "5.5", "/Name", "(5)"})
    void badLengthsAreControlledFailures(String length) {
        TestPdf pdf = TestPdf.create().obj(100, "<< /Length " + length + " >>\nstream\nHELLO\nendstream");
        assertThatThrownBy(() -> decode100(pdf)).isInstanceOf(PdfReadException.class);
    }

    @Test
    void missingLengthIsMalformed() {
        TestPdf pdf = TestPdf.create().obj(100, "<< >>\nstream\nHELLO\nendstream");
        assertThatThrownBy(() -> decode100(pdf)).isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void selfReferencingLengthIsDetected() {
        TestPdf pdf = TestPdf.create().obj(100, "<< /Length 100 0 R >>\nstream\nHELLO\nendstream");
        assertThatThrownBy(() -> decode100(pdf)).isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void lengthBeyondStreamLimitIsALimitError() {
        TestPdf pdf = TestPdf.create().stream(100, "", new byte[2000]);
        PdfReadLimits tight = DEFAULTS.toBuilder().maxStreamBytes(1000).build();
        assertThatThrownBy(() -> decode100(pdf, tight)).isInstanceOf(PdfReadLimitExceededException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ASCIIHexDecode", "ASCII85Decode", "LZWDecode", "DCTDecode", "JPXDecode",
            "CCITTFaxDecode", "RunLengthDecode", "Crypt", "JBIG2Decode"})
    void recognizedButUnsupportedFiltersFailLoudly(String filter) {
        TestPdf pdf = TestPdf.create().stream(100, "/Filter /" + filter, text("data"));
        assertThatThrownBy(() -> decode100(pdf)).isInstanceOf(UnsupportedPdfFilterException.class)
                .hasMessageContaining(filter);
    }

    @Test
    void unknownFilterAndUnsupportedLinkInAChainFail() {
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter /MadeUpDecode", text("x"))))
                .isInstanceOf(UnsupportedPdfFilterException.class);
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter [/ASCII85Decode /FlateDecode]", text("x"))))
                .isInstanceOf(UnsupportedPdfFilterException.class);
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter 5", text("x"))))
                .isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void corruptAndTruncatedFlateAreMalformed() {
        byte[] good = TestPdf.deflate("some reasonably long content ".repeat(50).getBytes(StandardCharsets.ISO_8859_1));
        byte[] truncated = java.util.Arrays.copyOf(good, good.length / 2);
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter /FlateDecode", truncated)))
                .isInstanceOf(MalformedPdfException.class);
        byte[] corrupt = good.clone();
        corrupt[0] = 0x00;
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter /FlateDecode", corrupt)))
                .isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void decompressionBombIsStoppedByTheDecodedSizeLimit() {
        byte[] bomb = TestPdf.deflate(new byte[64 << 20]);
        assertThat(bomb.length).isLessThan(100_000);
        PdfReadLimits tight = DEFAULTS.toBuilder().maxDecodedStreamBytes(1 << 20).build();
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter /FlateDecode", bomb), tight))
                .isInstanceOf(PdfReadLimitExceededException.class);
    }

    @Test
    void decompressionRatioLimitStopsBombsBelowTheAbsoluteLimit() {
        byte[] bomb = TestPdf.deflate(new byte[40 << 20]);
        PdfReadLimits ratio = DEFAULTS.toBuilder().maxDecompressionRatio(50).build();
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100, "/Filter /FlateDecode", bomb), ratio))
                .isInstanceOf(PdfReadLimitExceededException.class).hasMessageContaining("ratio");
    }

    @Test
    void pngPredictorsAllFiveRowTypes() {
        byte[] rows = {
                1, 10, 5, 5,       // Sub
                2, 1, 1, 1,        // Up
                3, 0, 0, 0,        // Average
                4, 0, 0, 0,        // Paeth
                0, 7, 8, 9};       // None
        byte[] expected = {10, 15, 20, 11, 16, 21, 5, 10, 15, 5, 10, 15, 7, 8, 9};
        TestPdf pdf = TestPdf.create().stream(100, "/Filter /FlateDecode /DecodeParms << /Predictor 15 /Columns 3 >>",
                TestPdf.deflate(rows));
        assertThat(decode100(pdf)).isEqualTo(expected);
    }

    @Test
    void pngPredictorWithSeveralColorsAndSubByteDepth() {
        // 2 colors, 8 bit: bytes per pixel 2. One Sub row of 2 pixels: (1,2),(3,4) -> (1,2),(4,6)
        TestPdf rgb = TestPdf.create().stream(100, "/Filter /FlateDecode /DecodeParms << /Predictor 11 /Colors 2 /Columns 2 >>",
                TestPdf.deflate(new byte[]{1, 1, 2, 3, 4}));
        assertThat(decode100(rgb)).isEqualTo(new byte[]{1, 2, 4, 6});
        // 1 bit, 10 columns -> 2 bytes per row; bytes per pixel is 1
        TestPdf bits = TestPdf.create().stream(100,
                "/Filter /FlateDecode /DecodeParms << /Predictor 12 /BitsPerComponent 1 /Columns 10 >>",
                TestPdf.deflate(new byte[]{2, 0x0F, (byte) 0xC0, 2, 0x01, 0x01}));
        assertThat(decode100(bits)).isEqualTo(new byte[]{0x0F, (byte) 0xC0, 0x10, (byte) 0xC1});
    }

    @Test
    void predictorOneIsIdentityAndTiffPredictorFailsLoudly() {
        byte[] plain = text("abc");
        assertThat(decode100(TestPdf.create().stream(100, "/Filter /FlateDecode /DecodeParms << /Predictor 1 >>",
                TestPdf.deflate(plain)))).isEqualTo(plain);
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100,
                "/Filter /FlateDecode /DecodeParms << /Predictor 2 /Columns 3 >>", TestPdf.deflate(plain))))
                .isInstanceOf(UnsupportedPdfFeatureException.class);
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100,
                "/Filter /FlateDecode /DecodeParms << /Predictor 7 >>", TestPdf.deflate(plain))))
                .isInstanceOf(UnsupportedPdfFeatureException.class);
    }

    @Test
    void invalidPredictorParametersAreMalformed() {
        byte[] data = TestPdf.deflate(new byte[16]);
        for (String parms : new String[]{"/Columns 0", "/Columns 99999999999", "/Colors 0", "/BitsPerComponent 3",
                "/Columns /Name", "/Columns 4000000 /Colors 32 /BitsPerComponent 16"}) {
            TestPdf pdf = TestPdf.create().stream(100, "/Filter /FlateDecode /DecodeParms << /Predictor 12 " + parms + " >>", data);
            assertThatThrownBy(() -> decode100(pdf)).as(parms).isInstanceOf(PdfReadException.class);
        }
        // not a whole number of rows / invalid row tag
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100,
                "/Filter /FlateDecode /DecodeParms << /Predictor 12 /Columns 3 >>", TestPdf.deflate(new byte[5]))))
                .isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> decode100(TestPdf.create().stream(100,
                "/Filter /FlateDecode /DecodeParms << /Predictor 12 /Columns 3 >>", TestPdf.deflate(new byte[]{9, 0, 0, 0}))))
                .isInstanceOf(MalformedPdfException.class);
    }
}
