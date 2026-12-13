package vn.fisca.font.vietnamese;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VietnameseLegacyFontTest {

    private static String unicode(String font, String text) {
        return VietnameseLegacyFont.detect(font).orElseThrow().toUnicode(text);
    }

    @Test
    void recognisesLegacyFontNames() {
        assertThat(VietnameseLegacyFont.detect(".VnTime")).hasValueSatisfying(font -> {
            assertThat(font.encoding()).isEqualTo(VietnameseLegacyEncoding.TCVN3);
            assertThat(font.capitals()).isFalse();
            assertThat(font.unicodeFamily()).isEqualTo("Times New Roman");
        });
        assertThat(VietnameseLegacyFont.detect(".VnArialH")).hasValueSatisfying(font -> {
            assertThat(font.capitals()).isTrue();
            assertThat(font.unicodeFamily()).isEqualTo("Arial");
        });
        assertThat(VietnameseLegacyFont.detect("ABCDEF+VnTimeH,Bold")).hasValueSatisfying(font -> {
            assertThat(font.encoding()).isEqualTo(VietnameseLegacyEncoding.TCVN3);
            assertThat(font.capitals()).isTrue();
        });
        assertThat(VietnameseLegacyFont.detect("VNI-Times-Bold")).hasValueSatisfying(font -> {
            assertThat(font.encoding()).isEqualTo(VietnameseLegacyEncoding.VNI);
            assertThat(font.unicodeFamily()).isEqualTo("Times New Roman");
        });
        assertThat(VietnameseLegacyFont.detect("VNI-Helve")).get()
                .extracting(VietnameseLegacyFont::unicodeFamily).isEqualTo("Arial");
        assertThat(VietnameseLegacyFont.detect(".VnCourier New")).get()
                .extracting(VietnameseLegacyFont::unicodeFamily).isEqualTo("Courier New");
        assertThat(VietnameseLegacyFont.detect("VPS Times")).get()
                .extracting(VietnameseLegacyFont::encoding).isEqualTo(VietnameseLegacyEncoding.VPS);
        assertThat(VietnameseLegacyFont.detect("VISCII Times")).get()
                .extracting(VietnameseLegacyFont::encoding).isEqualTo(VietnameseLegacyEncoding.VISCII);

        assertThat(VietnameseLegacyFont.detect("Times New Roman")).isEmpty();
        assertThat(VietnameseLegacyFont.detect("Verdana")).isEmpty();
        assertThat(VietnameseLegacyFont.detect("Vni")).isEmpty();
        assertThat(VietnameseLegacyFont.detect(null)).isEmpty();
    }

    @Test
    void decodesTcvn3() {
        assertThat(unicode(".VnTime", "Céng hoµ x· héi chñ nghÜa ViÖt Nam"))
                .isEqualTo("Cộng hoà xã hội chủ nghĩa Việt Nam");
        assertThat(unicode(".VnTime", "§éc lËp - Tù do - H¹nh phóc"))
                .isEqualTo("Độc lập - Tự do - Hạnh phúc");
        assertThat(unicode(".VnTimeH", "céng hoµ x· héi")).isEqualTo("CỘNG HOÀ XÃ HỘI");
    }

    @Test
    void decodesVni() {
        assertThat(unicode("VNI-Times", "Coäng hoøa xaõ hoäi chuû nghóa Vieät Nam"))
                .isEqualTo("Cộng hòa xã hội chủ nghĩa Việt Nam");
        assertThat(unicode("VNI-Times", "Ñoäc laäp - Töï do - Haïnh phuùc"))
                .isEqualTo("Độc lập - Tự do - Hạnh phúc");
        assertThat(unicode("VNI-Times", "COÄNG HOØA")).isEqualTo("CỘNG HÒA");
        assertThat(unicode("VNI-Times", "ÔÛ ñaây")).isEqualTo("Ở đây");
    }

    @Test
    void everyLetterOfEveryTableRoundTrips() {
        String letters = "àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ";
        for (VietnameseLegacyEncoding encoding : VietnameseLegacyEncoding.values()) {
            StringBuilder decoded = new StringBuilder();
            for (char letter : letters.toCharArray()) {
                decoded.append(encoding.decode(LegacyTestEncoder.encode(encoding, letter)));
            }
            assertThat(decoded.toString()).as(encoding.name()).isEqualTo(letters);
        }
    }

    @Test
    void leavesUnicodeTextAndOtherCharactersAlone() {
        assertThat(unicode(".VnTime", "Cộng hòa")).isEqualTo("Cộng hòa");
        assertThat(unicode(".VnTime", "Số 12/QĐ-UBND")).isEqualTo("Số 12/QĐ-UBND");
        assertThat(unicode(".VnTime", "ABC 123 (x)")).isEqualTo("ABC 123 (x)");
        assertThat(unicode(".VnTime", "")).isEmpty();
    }

    @Test
    void readsSymbolFontPrivateUseCharacters() {
        assertThat(unicode(".VnTime", "C\uF0E9ng")).isEqualTo("Cộng");
    }
}
