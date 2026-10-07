package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfObjectParserTest {

    private static PdfObject parse(String text) {
        return parse(text.getBytes(StandardCharsets.ISO_8859_1), PdfReadLimits.defaults());
    }

    private static PdfObject parse(byte[] bytes, PdfReadLimits limits) {
        PdfCursor cursor = new PdfCursor(new ByteArrayPdfSource(bytes), 0);
        return new PdfObjectParser(new PdfTokenizer(cursor, limits), limits).parseObject();
    }

    private static byte[] bytesOf(PdfObject object) {
        return ((PdfString) object).bytes();
    }

    @Test
    void booleansAndNull() {
        assertThat(parse("true")).isEqualTo(PdfBoolean.TRUE);
        assertThat(parse("false")).isEqualTo(PdfBoolean.FALSE);
        assertThat(parse("null")).isEqualTo(PdfNull.INSTANCE);
    }

    @Test
    void numbersInEveryLegalForm() {
        assertThat(parse("123")).isEqualTo(PdfNumber.of(123));
        assertThat(parse("-123")).isEqualTo(PdfNumber.of(-123));
        assertThat(parse("+4")).isEqualTo(PdfNumber.of(4));
        assertThat(parse("12.34")).isEqualTo(PdfNumber.of(12.34));
        assertThat(parse("-.5")).isEqualTo(PdfNumber.of(-0.5));
        assertThat(parse("5.")).isEqualTo(PdfNumber.of(5));
        assertThat(((PdfNumber) parse("5.25")).isInteger()).isFalse();
        assertThat(((PdfNumber) parse("7")).isInteger()).isTrue();
    }

    @Test
    void numbersRejectNanInfinityExponentsAndGarbage() {
        for (String bad : new String[]{"NaN", "Infinity", "1e5", "1.2.3", "--5", "+", "-", ".", "12abc", "0x10"}) {
            assertThatThrownBy(() -> parse(bad)).as(bad).isInstanceOf(MalformedPdfException.class);
        }
    }

    @Test
    void namesDecodeHashEscapes() {
        assertThat(parse("/Type")).isEqualTo(PdfName.of("Type"));
        assertThat(parse("/My#20Name")).isEqualTo(PdfName.of("My Name"));
        assertThat(parse("/A#42C")).isEqualTo(PdfName.of("ABC"));
        assertThat(parse("/")).isEqualTo(PdfName.of(""));
        assertThat(parse("/Caf#C3#A9")).isEqualTo(PdfName.of("Café"));
    }

    @Test
    void malformedNameEscapesAreRejected() {
        for (String bad : new String[]{"/A#", "/A#4", "/A#ZZ", "/A#00"}) {
            assertThatThrownBy(() -> parse(bad)).as(bad).isInstanceOf(MalformedPdfException.class);
        }
    }

    @Test
    void literalStringsHandleEveryEscape() {
        assertThat(bytesOf(parse("(Hello)"))).isEqualTo("Hello".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("(a\\(b\\)c)"))).isEqualTo("a(b)c".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("(a(b(c))d)"))).isEqualTo("a(b(c))d".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("(\\\\\\n\\r\\t\\b\\f)"))).isEqualTo(new byte[]{'\\', '\n', '\r', '\t', '\b', '\f'});
        assertThat(bytesOf(parse("(\\101\\60\\0053)"))).isEqualTo(new byte[]{'A', '0', 5, '3'});
        assertThat(bytesOf(parse("(\\400)"))).isEqualTo(new byte[]{0}); // high-order overflow ignored
        assertThat(bytesOf(parse("(ab\\\ncd)"))).isEqualTo("abcd".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("(ab\\\r\ncd)"))).isEqualTo("abcd".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("(a\r\nb\rc)"))).isEqualTo("a\nb\nc".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("(\\q)"))).isEqualTo(new byte[]{'q'});
        assertThat(bytesOf(parse("()"))).isEmpty();
    }

    @Test
    void hexStrings() {
        assertThat(bytesOf(parse("<48656C6C6F>"))).isEqualTo("Hello".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("<48 65\n6c 6C 6f>"))).isEqualTo("Hello".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(bytesOf(parse("<901FA>"))).isEqualTo(new byte[]{(byte) 0x90, 0x1F, (byte) 0xA0});
        assertThat(bytesOf(parse("<>"))).isEmpty();
        assertThatThrownBy(() -> parse("<48G5>")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("<4865")).isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void commentsAndEveryWhitespaceByteAreSkipped() {
        PdfObject array = parse("[1\u0000\t\n\f\r 2 % a comment ] 3\n 4]");
        assertThat(array).isEqualTo(PdfArray.of(PdfNumber.of(1), PdfNumber.of(2), PdfNumber.of(4)));
    }

    @Test
    void arraysHoldMixedObjects() {
        PdfObject array = parse("[ 1 /Name (Text) 5 0 R <41> true [2] ]");
        assertThat(array).isEqualTo(PdfArray.of(PdfNumber.of(1), PdfName.of("Name"), PdfString.ofLatin1("Text"),
                new PdfIndirectReference(5, 0), PdfString.ofLatin1("A"), PdfBoolean.TRUE, PdfArray.of(PdfNumber.of(2))));
    }

    @Test
    void referencesAreNotConfusedWithNumbers() {
        assertThat(parse("[12 0 R 12 0 12]")).isEqualTo(PdfArray.of(new PdfIndirectReference(12, 0), PdfNumber.of(12),
                PdfNumber.of(0), PdfNumber.of(12)));
        assertThat(parse("[1 2]")).isEqualTo(PdfArray.of(PdfNumber.of(1), PdfNumber.of(2)));
    }

    @Test
    void signedNumbersAreNeverReferenceParts() {
        assertThatThrownBy(() -> parse("[-1 0 R]")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("[1 +0 R]")).isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void referenceRangesAreValidated() {
        assertThatThrownBy(() -> parse("1 70000 R")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("99999999999999 0 R")).isInstanceOf(MalformedPdfException.class);
        assertThat(parse("0 0 R")).isEqualTo(PdfNull.INSTANCE);
    }

    @Test
    void dictionaryLastDuplicateWinsAndNullValuesAreDropped() {
        PdfDictionary dictionary = (PdfDictionary) parse("<< /Type /Page /Parent 2 0 R /A 1 /A 2 /Gone null /Back 5 /Back null >>");
        assertThat(dictionary.get("Type")).isEqualTo(PdfName.of("Page"));
        assertThat(dictionary.get("Parent")).isEqualTo(new PdfIndirectReference(2, 0));
        assertThat(dictionary.get("A")).isEqualTo(PdfNumber.of(2));
        assertThat(dictionary.get("Gone")).isNull();
        assertThat(dictionary.get("Back")).isNull();
    }

    @Test
    void dictionaryKeysMustBeNames() {
        assertThatThrownBy(() -> parse("<< 1 2 >>")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("<< /A >>")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("<< /A 1")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("[1 2")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("(abc")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("<< /A 1 ]")).isInstanceOf(MalformedPdfException.class);
        assertThatThrownBy(() -> parse("")).isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void nestingDepthIsLimited() {
        String deep = "[".repeat(200) + "]".repeat(200);
        assertThatThrownBy(() -> parse(deep)).isInstanceOf(MalformedPdfException.class);
        String deepStringParens = "(" + "(".repeat(200) + ")".repeat(200) + ")";
        assertThatThrownBy(() -> parse(deepStringParens)).isInstanceOf(MalformedPdfException.class);
        String ok = "[".repeat(50) + "]".repeat(50);
        assertThat(parse(ok)).isInstanceOf(PdfArray.class);
    }

    @Test
    void sizeLimitsApply() {
        PdfReadLimits tight = PdfReadLimits.defaults().toBuilder().maxArrayEntries(10).maxStringBytes(8)
                .maxNestingDepth(5).build();
        assertThatThrownBy(() -> parse("[1 2 3 4 5 6 7 8 9 10 11]".getBytes(StandardCharsets.ISO_8859_1), tight))
                .isInstanceOf(PdfReadLimitExceededException.class);
        assertThatThrownBy(() -> parse("(123456789)".getBytes(StandardCharsets.ISO_8859_1), tight))
                .isInstanceOf(PdfReadLimitExceededException.class);
        assertThatThrownBy(() -> parse("<313233343536373839>".getBytes(StandardCharsets.ISO_8859_1), tight))
                .isInstanceOf(PdfReadLimitExceededException.class);
        assertThatThrownBy(() -> parse("/123456789".getBytes(StandardCharsets.ISO_8859_1), tight))
                .isInstanceOf(PdfReadLimitExceededException.class);
    }

    @Test
    void strayDelimitersAreRejected() {
        for (String bad : new String[]{")", ">", "}", "{", ">>", "endobj", "obj"}) {
            assertThatThrownBy(() -> parse(bad)).as(bad).isInstanceOf(MalformedPdfException.class);
        }
    }
}
