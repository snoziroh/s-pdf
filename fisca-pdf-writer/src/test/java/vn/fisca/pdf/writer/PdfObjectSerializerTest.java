package vn.fisca.pdf.writer;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfObjectSerializerTest {

    @Test
    void simpleObjects() {
        assertThat(PdfObjectSerializer.toText(PdfNull.INSTANCE)).isEqualTo("null");
        assertThat(PdfObjectSerializer.toText(PdfBoolean.TRUE)).isEqualTo("true");
        assertThat(PdfObjectSerializer.toText(PdfBoolean.FALSE)).isEqualTo("false");
        assertThat(PdfObjectSerializer.toText(PdfNumber.of(42))).isEqualTo("42");
        assertThat(PdfObjectSerializer.toText(PdfNumber.of(-3.25))).isEqualTo("-3.25");
        assertThat(PdfObjectSerializer.toText(new PdfIndirectReference(12, 0))).isEqualTo("12 0 R");
    }

    @Test
    void namesEscapeDelimitersSpacesAndNonAscii() {
        assertThat(PdfObjectSerializer.toText(PdfName.of("Type"))).isEqualTo("/Type");
        assertThat(PdfObjectSerializer.toText(PdfName.of("A B"))).isEqualTo("/A#20B");
        assertThat(PdfObjectSerializer.toText(PdfName.of("a/b(c)#"))).isEqualTo("/a#2Fb#28c#29#23");
        assertThat(PdfObjectSerializer.toText(PdfName.of("é"))).isEqualTo("/#C3#A9");
        assertThat(PdfObjectSerializer.toText(PdfName.of(""))).isEqualTo("/");
    }

    @Test
    void stringsEscapeParenthesesBackslashesAndControlBytes() {
        assertThat(PdfObjectSerializer.toText(PdfString.ofLatin1("Hello Fisca PDF"))).isEqualTo("(Hello Fisca PDF)");
        assertThat(PdfObjectSerializer.toText(PdfString.ofLatin1("a(b)c\\d"))).isEqualTo("(a\\(b\\)c\\\\d)");
        assertThat(PdfObjectSerializer.toText(PdfString.ofLatin1("l1\nl2\r\t"))).isEqualTo("(l1\\nl2\\r\\t)");
        assertThat(PdfObjectSerializer.toText(PdfString.ofBytes(new byte[]{0, 1, (byte) 0xE9, (byte) 0xFF})))
                .isEqualTo("(\\000\\001\\351\\377)");
    }

    @Test
    void arraysAndDictionariesNest() {
        PdfArray array = PdfArray.of(PdfNumber.of(0), PdfNumber.of(0.5), PdfName.of("N"), new PdfIndirectReference(3));
        assertThat(PdfObjectSerializer.toText(array)).isEqualTo("[0 0.5 /N 3 0 R]");
        assertThat(PdfObjectSerializer.toText(PdfArray.of())).isEqualTo("[]");

        PdfDictionary dictionary = PdfDictionary.builder()
                .putName("Type", "Catalog")
                .put("Pages", new PdfIndirectReference(2))
                .put("Inner", PdfDictionary.builder().put("K", array).build())
                .build();
        assertThat(PdfObjectSerializer.toText(dictionary))
                .isEqualTo("<< /Type /Catalog /Pages 2 0 R /Inner << /K [0 0.5 /N 3 0 R] >> >>");
        assertThat(PdfObjectSerializer.toText(PdfDictionary.empty())).isEqualTo("<< >>");
    }

    @Test
    void streamsCarryTheirComputedLength() {
        PdfStream stream = PdfStream.of(PdfDictionary.builder().putName("Type", "XObject").build(),
                "BT ET".getBytes(StandardCharsets.US_ASCII));
        assertThat(PdfObjectSerializer.toText(stream))
                .isEqualTo("<< /Type /XObject /Length 5 >>\nstream\nBT ET\nendstream");
    }

    @Test
    void streamsCannotBeNested() {
        PdfStream stream = PdfStream.of(PdfDictionary.empty(), new byte[0]);
        assertThatThrownBy(() -> PdfObjectSerializer.toText(PdfArray.of(stream)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PdfObjectSerializer.toText(PdfDictionary.builder().put("S", stream).build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outputIsDeterministic() {
        PdfDictionary dictionary = PdfDictionary.builder().putName("B", "x").putName("A", "y").build();
        assertThat(PdfObjectSerializer.toBytes(dictionary)).isEqualTo(PdfObjectSerializer.toBytes(dictionary));
        assertThat(PdfObjectSerializer.toText(dictionary)).isEqualTo("<< /B /x /A /y >>");
    }
}
