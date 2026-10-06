package vn.fisca.pdf.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfObjectModelTest {

    @Test
    void numbersNeverUseExponentsOrTrailingZeros() {
        assertThat(PdfNumber.of(12).toPdf()).isEqualTo("12");
        assertThat(PdfNumber.of(595.28).toPdf()).isEqualTo("595.28");
        assertThat(PdfNumber.of(1.0).toPdf()).isEqualTo("1");
        assertThat(PdfNumber.of(0.000001).toPdf()).isEqualTo("0");
        assertThat(PdfNumber.of(1e10).toPdf()).isEqualTo("10000000000");
        assertThat(PdfNumber.of(-0.5).toPdf()).isEqualTo("-0.5");
        assertThat(PdfNumber.of(1.0 / 3).toPdf()).isEqualTo("0.33333");
        assertThat(PdfNumber.of(-0.0).toPdf()).isEqualTo("0");
        assertThat(PdfNumber.of(7).isInteger()).isTrue();
        assertThat(PdfNumber.of(7.5).isInteger()).isFalse();
    }

    @Test
    void numbersRejectNonFiniteValues() {
        assertThatThrownBy(() -> PdfNumber.of(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PdfNumber.of(Double.POSITIVE_INFINITY)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stringsAreCopiedAndCompareByContent() {
        byte[] source = {1, 2, 3};
        PdfString string = PdfString.ofBytes(source);
        source[0] = 99;
        assertThat(string.bytes()).containsExactly(1, 2, 3);
        string.bytes()[1] = 99;
        assertThat(string.bytes()).containsExactly(1, 2, 3);
        assertThat(string).isEqualTo(PdfString.ofBytes(new byte[]{1, 2, 3}));
    }

    @Test
    void latin1StringsRejectWiderCharacters() {
        assertThat(PdfString.ofLatin1("café").bytes()).containsExactly('c', 'a', 'f', 0xE9 - 256);
        assertThatThrownBy(() -> PdfString.ofLatin1("Việt")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dictionariesKeepInsertionOrderAndAreImmutable() {
        PdfDictionary dictionary = PdfDictionary.builder()
                .putName("Type", "Page")
                .putInt("Rotate", 90)
                .putName("Alpha", "First")
                .build();
        assertThat(dictionary.entries().keySet())
                .extracting(PdfName::value).containsExactly("Type", "Rotate", "Alpha");
        assertThatThrownBy(() -> dictionary.entries().put(PdfName.of("X"), PdfNull.INSTANCE))
                .isInstanceOf(UnsupportedOperationException.class);
        PdfDictionary changed = dictionary.with("Rotate", PdfNumber.of(180));
        assertThat(dictionary.get("Rotate")).isEqualTo(PdfNumber.of(90));
        assertThat(changed.get("Rotate")).isEqualTo(PdfNumber.of(180));
        assertThat(changed.entries().keySet()).extracting(PdfName::value).containsExactly("Type", "Rotate", "Alpha");
    }

    @Test
    void arraysAreImmutableCopies() {
        java.util.ArrayList<PdfObject> source = new java.util.ArrayList<>(List.of(PdfNumber.of(1)));
        PdfArray array = new PdfArray(source);
        source.add(PdfNumber.of(2));
        assertThat(array.size()).isEqualTo(1);
        assertThatThrownBy(() -> array.items().add(PdfNull.INSTANCE)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void streamsRejectAnExplicitLengthAndCopyTheirData() {
        PdfDictionary withLength = PdfDictionary.builder().putInt("Length", 3).build();
        assertThatThrownBy(() -> PdfStream.of(withLength, new byte[3])).isInstanceOf(IllegalArgumentException.class);
        byte[] data = {5, 6};
        PdfStream stream = PdfStream.of(PdfDictionary.empty(), data);
        data[0] = 0;
        assertThat(stream.data()).containsExactly(5, 6);
        assertThat(stream.length()).isEqualTo(2);
    }

    @Test
    void referencesAndIndirectObjectsValidateTheirNumbers() {
        assertThatThrownBy(() -> new PdfIndirectReference(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PdfIndirectReference(1, 65_536)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PdfIndirectObject(new PdfIndirectReference(1), new PdfIndirectReference(2)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
