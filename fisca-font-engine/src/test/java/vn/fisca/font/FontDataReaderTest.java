package vn.fisca.font;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FontDataReaderTest {

    private static FontDataReader reader(int... bytes) {
        byte[] data = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            data[i] = (byte) bytes[i];
        }
        return FontDataReader.of(data);
    }

    @Test
    void readsBigEndianIntegers() {
        FontDataReader r = reader(0xFF, 0x80, 0x12, 0x34, 0xFF, 0xFE, 0x12, 0x34, 0x56, 0x78, 0xFF, 0xFF, 0xFF, 0xFE);
        assertThat(r.u8()).isEqualTo(255);
        assertThat(r.i8()).isEqualTo(-128);
        assertThat(r.u16()).isEqualTo(0x1234);
        assertThat(r.i16()).isEqualTo(-2);
        assertThat(r.u32()).isEqualTo(0x12345678L);
        assertThat(r.i32()).isEqualTo(-2);
        assertThat(r.remaining()).isZero();
    }

    @Test
    void u32DoesNotGoNegative() {
        assertThat(reader(0xFF, 0xFF, 0xFF, 0xFF).u32()).isEqualTo(4_294_967_295L);
    }

    @Test
    void readsFixedFwordUfwordTagAndDateTime() {
        FontDataReader r = reader(0x00, 0x01, 0x80, 0x00, 0xFF, 0x38, 0xFF, 0x38, 'g', 'l', 'y', 'f',
                0, 0, 0, 1, 0, 0, 0, 2);
        assertThat(r.fixed()).isEqualTo(1.5);
        assertThat(r.fword()).isEqualTo(-200);
        assertThat(r.ufword()).isEqualTo(0xFF38);
        assertThat(r.tag()).isEqualTo("glyf");
        assertThat(r.longDateTime()).isEqualTo((1L << 32) | 2L);
    }

    @Test
    void negativeFixedAndNegativeDateTimeKeepTheirSign() {
        assertThat(reader(0xFF, 0xFF, 0x00, 0x00).fixed()).isEqualTo(-1.0);
        assertThat(reader(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF).longDateTime()).isEqualTo(-1L);
    }

    @Test
    void slicesAndSeeksAreBounded() {
        FontDataReader r = reader(1, 2, 3, 4, 5, 6);
        FontDataReader slice = r.slice(2, 3);
        assertThat(slice.length()).isEqualTo(3);
        assertThat(slice.u8()).isEqualTo(3);
        assertThat(slice.u16At(1)).isEqualTo(0x0405);
        assertThat(r.position()).isZero();
        r.seek(6);
        assertThat(r.remaining()).isZero();
        assertThat(r.bytes(0)).isEmpty();

        assertThatThrownBy(() -> r.seek(7)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.seek(-1)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.skip(1)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.slice(5, 2)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.slice(-1, 1)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.slice(0, 0xFFFFFFFFL)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> slice.u8At(3)).isInstanceOf(FontFormatException.class);
    }

    @Test
    void readsPastTheEndFailWithFontFormatException() {
        FontDataReader r = reader(1, 2, 3);
        assertThatThrownBy(r::u32).isInstanceOf(FontFormatException.class);
        assertThat(r.position()).as("a failed read does not move the position").isZero();
        assertThatThrownBy(() -> r.bytes(4)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.bytes(-1)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.bytes(Integer.MAX_VALUE)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.u16At(Long.MAX_VALUE - 1)).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> r.u32At(-4)).isInstanceOf(FontFormatException.class);
    }
}
