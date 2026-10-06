package vn.fisca.font;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Bounds-checked big-endian reader over a window of a byte array, as all TrueType/OpenType data is big-endian.
 * Every read, seek, skip and slice is validated against the window, so malformed offsets and lengths surface as
 * {@link FontFormatException} and never as array-index errors or oversized allocations. Slices share the underlying
 * array and have independent positions. Not thread-safe (the position is mutable); the random-access
 * {@code ...At} methods never move it.
 */
public final class FontDataReader {

    private final byte[] data;
    private final int start;
    private final int length;
    private int position;

    private FontDataReader(byte[] data, int start, int length) {
        this.data = data;
        this.start = start;
        this.length = length;
    }

    public static FontDataReader of(byte[] data) {
        return new FontDataReader(data, 0, data.length);
    }

    /** Size of this window in bytes. */
    public int length() {
        return length;
    }

    public int position() {
        return position;
    }

    public int remaining() {
        return length - position;
    }

    public void seek(long newPosition) {
        if (newPosition < 0 || newPosition > length) {
            throw new FontFormatException("Seek to " + newPosition + " outside 0.." + length);
        }
        position = (int) newPosition;
    }

    public void skip(long count) {
        if (count < 0 || count > remaining()) {
            throw new FontFormatException("Skip of " + count + " bytes with only " + remaining() + " left");
        }
        position += (int) count;
    }

    /** A window of {@code length} bytes starting at {@code offset} within this window; position starts at 0. */
    public FontDataReader slice(long offset, long sliceLength) {
        if (offset < 0 || sliceLength < 0 || offset > length - sliceLength) {
            throw new FontFormatException(
                    "Slice " + offset + "+" + sliceLength + " outside the " + length + "-byte window");
        }
        return new FontDataReader(data, start + (int) offset, (int) sliceLength);
    }

    public int u8() {
        return data[take(1)] & 0xFF;
    }

    public int i8() {
        return data[take(1)];
    }

    public int u16() {
        int at = take(2);
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }

    public int i16() {
        return (short) u16();
    }

    public long u32() {
        int at = take(4);
        return ((long) (data[at] & 0xFF) << 24) | ((data[at + 1] & 0xFF) << 16)
                | ((data[at + 2] & 0xFF) << 8) | (data[at + 3] & 0xFF);
    }

    public int i32() {
        return (int) u32();
    }

    /** 16.16 fixed-point number. */
    public double fixed() {
        return i32() / 65536.0;
    }

    /** FWORD: a signed value in font design units. */
    public int fword() {
        return i16();
    }

    /** UFWORD: an unsigned value in font design units. */
    public int ufword() {
        return u16();
    }

    /** LONGDATETIME: signed seconds since 1904-01-01 00:00 UTC. */
    public long longDateTime() {
        long high = u32();
        long low = u32();
        return (high << 32) | low;
    }

    /** A four-character tag, ISO-8859-1. */
    public String tag() {
        return new String(bytes(4), StandardCharsets.ISO_8859_1);
    }

    public byte[] bytes(int count) {
        if (count < 0) {
            throw new FontFormatException("Negative byte count " + count);
        }
        int at = take(count);
        return Arrays.copyOfRange(data, at, at + count);
    }

    public int u8At(long offset) {
        return data[locate(offset, 1)] & 0xFF;
    }

    public int u16At(long offset) {
        int at = locate(offset, 2);
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }

    public int i16At(long offset) {
        return (short) u16At(offset);
    }

    public long u32At(long offset) {
        int at = locate(offset, 4);
        return ((long) (data[at] & 0xFF) << 24) | ((data[at + 1] & 0xFF) << 16)
                | ((data[at + 2] & 0xFF) << 8) | (data[at + 3] & 0xFF);
    }

    private int take(int count) {
        if (count > length - position) {
            throw new FontFormatException(
                    "Read of " + count + " bytes at " + position + " runs past the " + length + "-byte window");
        }
        int at = start + position;
        position += count;
        return at;
    }

    private int locate(long offset, int count) {
        if (offset < 0 || offset > length - count) {
            throw new FontFormatException(
                    "Read of " + count + " bytes at " + offset + " outside the " + length + "-byte window");
        }
        return start + (int) offset;
    }
}
