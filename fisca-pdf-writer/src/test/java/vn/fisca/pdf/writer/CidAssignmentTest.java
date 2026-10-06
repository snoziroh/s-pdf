package vn.fisca.pdf.writer;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.MissingGlyphException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CidAssignmentTest {

    /** 'a' and 'b' share glyph 5; 'c' is 6; everything else under U+0100 is unmapped. */
    private static final StubFontFace FACE = StubFontFace.mapping(10, cp -> switch (cp) {
        case 'a', 'b' -> 5;
        case 'c' -> 6;
        case 0x1F600 -> 7;
        default -> 0;
    });

    @Test
    void assignsCidsInFirstUseOrderStartingAfterNotdef() {
        CidAssignment cids = new CidAssignment(FACE, "Stub");
        assertThat(cids.maxCid()).isZero();
        assertThat(cids.cidFor('c')).isEqualTo(1);
        assertThat(cids.cidFor('a')).isEqualTo(2);
        assertThat(cids.cidFor('c')).as("reused").isEqualTo(1);
        assertThat(cids.maxCid()).isEqualTo(2);
        assertThat(cids.glyphId(0)).isZero();
        assertThat(cids.glyphId(1)).isEqualTo(6);
        assertThat(cids.glyphId(2)).isEqualTo(5);
        assertThat(cids.codePointsByCid()).containsExactly(-1, (int) 'c', (int) 'a');
    }

    @Test
    void codePointsSharingAGlyphKeepSeparateCidsSoToUnicodeStaysExact() {
        CidAssignment cids = new CidAssignment(FACE, "Stub");
        int a = cids.cidFor('a');
        int b = cids.cidFor('b');
        assertThat(a).isNotEqualTo(b);
        assertThat(cids.glyphId(a)).isEqualTo(cids.glyphId(b)).isEqualTo(5);
    }

    @Test
    void identicalUsageGivesIdenticalAssignments() {
        CidAssignment first = new CidAssignment(FACE, "Stub");
        CidAssignment second = new CidAssignment(FACE, "Stub");
        for (CidAssignment cids : List.of(first, second)) {
            PdfTextEncoder.encode("cabac😀", cids);
        }
        assertThat(first.codePointsByCid()).isEqualTo(second.codePointsByCid());
    }

    @Test
    void encodesTwoByteBigEndianCodesPerCodePoint() {
        CidAssignment cids = new CidAssignment(FACE, "Stub");
        assertThat(PdfTextEncoder.encode("cab", cids)).containsExactly(0, 1, 0, 2, 0, 3);
        assertThat(PdfTextEncoder.encode("", cids)).isEmpty();
        assertThat(PdfTextEncoder.encode("😀", cids)).as("one code point, one code, not two chars")
                .containsExactly(0, 4);
    }

    @Test
    void missingGlyphFailsWithoutAssigningAnything() {
        CidAssignment cids = new CidAssignment(FACE, "Stub");
        assertThatThrownBy(() -> PdfTextEncoder.encode("abéc", cids))
                .isInstanceOf(MissingGlyphException.class)
                .satisfies(e -> assertThat(((MissingGlyphException) e).codePoint()).isEqualTo(0xE9))
                .hasMessageContaining("U+00E9");
        assertThat(cids.maxCid()).isZero();
        assertThatThrownBy(() -> cids.cidFor(0xD800)).isInstanceOf(MissingGlyphException.class);
    }

    @Test
    void aMappingPastTheGlyphCountIsAMissingGlyph() {
        StubFontFace broken = StubFontFace.mapping(10, cp -> cp == 'a' ? 10 : 0);
        assertThatThrownBy(() -> new CidAssignment(broken, "Stub").cidFor('a'))
                .isInstanceOf(MissingGlyphException.class);
    }

    @Test
    void cidSpaceEndsAt65535() {
        StubFontFace wide = StubFontFace.mapping(65_535, cp -> cp >= 0x100 && cp < 0x20000 ? 1 + cp % 60_000 : 0);
        CidAssignment cids = new CidAssignment(wide, "Wide");
        int last = 0;
        for (int cp = 0x100; last < CidAssignment.MAX_CID; cp++) {
            if (cp >= 0xD800 && cp <= 0xDFFF) {
                continue; // a lone surrogate is never a supported character
            }
            last = cids.cidFor(cp);
            if (last == CidAssignment.MAX_CID) {
                break;
            }
        }
        assertThat(last).isEqualTo(CidAssignment.MAX_CID);
        assertThat(cids.maxCid()).isEqualTo(0xFFFF);
        assertThat(cids.codePointsByCid()).hasSize(0x10000);
        // The next distinct character no longer fits in two bytes; it must fail loudly, not wrap.
        assertThatThrownBy(() -> cids.cidFor(0x1F000)).isInstanceOf(IllegalStateException.class);
        assertThat(cids.cidFor(0x100)).as("existing mappings still work").isEqualTo(1);
    }
}
