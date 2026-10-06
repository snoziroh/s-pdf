package vn.fisca.pdf.writer;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToUnicodeCMapTest {

    private static String cmap(List<Integer> cps) {
        return new String(ToUnicodeCMap.build(cps), StandardCharsets.US_ASCII);
    }

    @Test
    void mapsCidsToUtf16BeIncludingSurrogatePairs() {
        String text = cmap(List.of(-1, 0x58, 0x1EA0, 0x1F600, 0x10FFFF));
        assertThat(text).contains("4 beginbfchar\n<0001> <0058>\n<0002> <1EA0>\n<0003> <D83DDE00>\n<0004> <DBFFDFFF>\nendbfchar");
        assertThat(text).doesNotContain("<0000> <00");
    }

    @Test
    void hasTheStructureOfAToUnicodeCMap() {
        String text = cmap(List.of(-1, 65));
        assertThat(text).startsWith("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
                .contains("/CMapType 2 def", "1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange")
                .endsWith("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n");
    }

    @Test
    void splitsEntriesIntoBlocksOfAtMost100() {
        List<Integer> cps = new ArrayList<>(List.of(-1));
        for (int i = 0; i < 250; i++) {
            cps.add(0x100 + i);
        }
        String text = cmap(cps);
        assertThat(text).contains("100 beginbfchar", "50 beginbfchar");
        assertThat(text.split("beginbfchar", -1)).hasSize(4);
        assertThat(text).contains("<0064> <0163>", "<0065> <0164>", "<00FA> <01F9>");
    }

    @Test
    void emptyFontsGetNoBfcharSection() {
        assertThat(cmap(List.of(-1))).doesNotContain("beginbfchar");
    }

    @Test
    void isDeterministicAndRejectsNonScalarValues() {
        List<Integer> cps = List.of(-1, 120, 0x1F600);
        assertThat(ToUnicodeCMap.build(cps)).isEqualTo(ToUnicodeCMap.build(cps));
        assertThatThrownBy(() -> ToUnicodeCMap.utf16Hex(0xD800)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToUnicodeCMap.utf16Hex(0x110000)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ToUnicodeCMap.utf16Hex(0x41)).isEqualTo("0041");
    }
}
