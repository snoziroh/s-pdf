package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Applies a stream's /Filter chain. FlateDecode, LZWDecode (both with PNG predictors 10-15 or TIFF predictor 2),
 * ASCIIHexDecode, ASCII85Decode and RunLengthDecode are decoded. Image codecs (DCT, JPX, CCITT, JBIG2) and Crypt are
 * recognized by name and rejected with {@link UnsupportedPdfFilterException} by {@link #decode}, so stored bytes can
 * never be mistaken for decoded ones; {@link #decodePartially} stops in front of them instead and reports what is left.
 */
final class PdfStreamDecoder {

    private static final Set<String> RECOGNIZED = Set.of("FlateDecode", "ASCIIHexDecode", "ASCII85Decode",
            "LZWDecode", "DCTDecode", "JPXDecode", "CCITTFaxDecode", "RunLengthDecode", "Crypt",
            // abbreviations are only legal in inline images but are named here for a clear error
            "Fl", "AHx", "A85", "LZW", "DCT", "CCF", "RL", "JBIG2Decode");
    private static final long RATIO_FREE_BYTES = 16L << 20;

    private final PdfReadLimits limits;

    PdfStreamDecoder(PdfReadLimits limits) {
        this.limits = limits;
    }

    byte[] decode(PdfStream stream, Dereferencer deref) {
        PdfPartialDecode partial = decodePartially(stream, deref);
        if (!partial.remainingFilters().isEmpty()) {
            String filter = partial.remainingFilters().get(0);
            throw new UnsupportedPdfFilterException(RECOGNIZED.contains(filter)
                    ? "Stream filter /" + filter + " is recognized but not supported yet"
                    : "Unknown stream filter /" + filter);
        }
        return partial.data();
    }

    /**
     * Decodes the leading general-purpose filters and stops at the first image codec (or unknown filter), returning the
     * bytes so far together with the filters still to apply. An image stored as {@code [/ASCII85Decode /DCTDecode]}
     * thus comes back as the JPEG bytes with {@code remainingFilters = [DCTDecode]}.
     */
    PdfPartialDecode decodePartially(PdfStream stream, Dereferencer deref) {
        PdfDictionary dictionary = stream.dictionary();
        List<String> filters = filterNames(deref.deref(dictionary.get("Filter")), deref);
        List<PdfDictionary> parameters = decodeParameters(deref.deref(dictionary.get("DecodeParms")), deref, filters.size());
        byte[] data = stream.data();
        for (int i = 0; i < filters.size(); i++) {
            String filter = filters.get(i);
            int encodedLength = data.length;
            switch (filter) {
                case "FlateDecode", "Fl" -> data = predict(inflate(data), parameters.get(i), deref);
                case "LZWDecode", "LZW" -> data = predict(
                        lzw(data, integer(parameters.get(i), "EarlyChange", 1, deref) != 0), parameters.get(i), deref);
                case "ASCIIHexDecode", "AHx" -> data = asciiHex(data);
                case "ASCII85Decode", "A85" -> data = ascii85(data);
                case "RunLengthDecode", "RL" -> data = runLength(data);
                default -> {
                    return new PdfPartialDecode(data, List.copyOf(filters.subList(i, filters.size())),
                            List.copyOf(parameters.subList(i, parameters.size())));
                }
            }
            checkDecodedSize(data.length, encodedLength);
        }
        return new PdfPartialDecode(data, List.of(), List.of());
    }

    private byte[] asciiHex(byte[] input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length / 2 + 1);
        int high = -1;
        for (byte b : input) {
            int c = b & 0xFF;
            if (c == '>') {
                break;
            }
            if (isWhitespace(c)) {
                continue;
            }
            int value = PdfTokenizer.hexValue(c);
            if (value < 0) {
                throw new MalformedPdfException("Invalid character in ASCIIHexDecode data: 0x" + Integer.toHexString(c));
            }
            if (high < 0) {
                high = value;
            } else {
                out.write((high << 4) | value);
                high = -1;
            }
            checkDecodedSize(out.size(), input.length);
        }
        if (high >= 0) {
            out.write(high << 4);
        }
        return out.toByteArray();
    }

    private byte[] ascii85(byte[] input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length);
        long tuple = 0;
        int count = 0;
        int i = 0;
        if (input.length >= 2 && input[0] == '<' && input[1] == '~') {
            i = 2;
        }
        for (; i < input.length; i++) {
            int c = input[i] & 0xFF;
            if (c == '~') {
                break;
            }
            if (isWhitespace(c)) {
                continue;
            }
            if (c == 'z' && count == 0) {
                out.write(0);
                out.write(0);
                out.write(0);
                out.write(0);
                continue;
            }
            if (c < '!' || c > 'u') {
                throw new MalformedPdfException("Invalid character in ASCII85Decode data: 0x" + Integer.toHexString(c));
            }
            tuple = tuple * 85 + (c - '!');
            if (++count == 5) {
                if (tuple > 0xFFFFFFFFL) {
                    throw new MalformedPdfException("ASCII85Decode group overflows 32 bits");
                }
                out.write((int) (tuple >>> 24));
                out.write((int) (tuple >>> 16));
                out.write((int) (tuple >>> 8));
                out.write((int) tuple);
                tuple = 0;
                count = 0;
            }
            checkDecodedSize(out.size(), input.length);
        }
        if (count == 1) {
            throw new MalformedPdfException("ASCII85Decode data ends with a single character group");
        }
        if (count > 1) {
            for (int pad = count; pad < 5; pad++) {
                tuple = tuple * 85 + 84;
            }
            for (int k = 0; k < count - 1; k++) {
                out.write((int) (tuple >>> (24 - 8 * k)));
            }
        }
        return out.toByteArray();
    }

    private byte[] runLength(byte[] input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length * 2);
        int i = 0;
        while (i < input.length) {
            int length = input[i++] & 0xFF;
            if (length == 128) {
                break;
            }
            if (length < 128) {
                int copy = length + 1;
                if (i + copy > input.length) {
                    throw new MalformedPdfException("RunLengthDecode literal run is truncated");
                }
                out.write(input, i, copy);
                i += copy;
            } else {
                if (i >= input.length) {
                    throw new MalformedPdfException("RunLengthDecode repeat run is truncated");
                }
                int value = input[i++] & 0xFF;
                for (int k = 0; k < 257 - length; k++) {
                    out.write(value);
                }
            }
            checkDecodedSize(out.size(), input.length);
        }
        return out.toByteArray();
    }

    private byte[] lzw(byte[] input, boolean earlyChange) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length * 3);
        byte[][] table = new byte[4096][];
        for (int i = 0; i < 256; i++) {
            table[i] = new byte[]{(byte) i};
        }
        int next = 258;
        int codeLength = 9;
        byte[] previous = null;
        long bitBuffer = 0;
        int bitCount = 0;
        int position = 0;
        while (true) {
            while (bitCount < codeLength && position < input.length) {
                bitBuffer = (bitBuffer << 8) | (input[position++] & 0xFF);
                bitCount += 8;
            }
            if (bitCount < codeLength) {
                break;
            }
            int code = (int) ((bitBuffer >>> (bitCount - codeLength)) & ((1 << codeLength) - 1));
            bitCount -= codeLength;
            if (code == 256) {
                next = 258;
                codeLength = 9;
                previous = null;
                continue;
            }
            if (code == 257) {
                break;
            }
            byte[] entry;
            if (code < next && table[code] != null) {
                entry = table[code];
            } else if (code == next && previous != null) {
                entry = append(previous, previous[0]);
            } else {
                throw new MalformedPdfException("Invalid LZW code " + code);
            }
            out.write(entry, 0, entry.length);
            checkDecodedSize(out.size(), input.length);
            if (previous != null && next < 4096) {
                table[next++] = append(previous, entry[0]);
            }
            previous = entry;
            int limit = earlyChange ? next + 1 : next;
            if (limit >= 512 && codeLength == 9) {
                codeLength = 10;
            } else if (limit >= 1024 && codeLength == 10) {
                codeLength = 11;
            } else if (limit >= 2048 && codeLength == 11) {
                codeLength = 12;
            }
        }
        return out.toByteArray();
    }

    private static byte[] append(byte[] prefix, byte last) {
        byte[] result = java.util.Arrays.copyOf(prefix, prefix.length + 1);
        result[prefix.length] = last;
        return result;
    }

    private static boolean isWhitespace(int c) {
        return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32;
    }

    private static List<String> filterNames(PdfObject filter, Dereferencer deref) {
        List<String> names = new ArrayList<>();
        if (filter instanceof PdfName name) {
            names.add(name.value());
        } else if (filter instanceof PdfArray array) {
            for (PdfObject item : array.items()) {
                if (deref.deref(item) instanceof PdfName name) {
                    names.add(name.value());
                } else {
                    throw new MalformedPdfException("/Filter array contains a non-name");
                }
            }
        } else if (filter != null && filter != PdfNull.INSTANCE) {
            throw new MalformedPdfException("/Filter must be a name or an array of names");
        }
        return names;
    }

    private static List<PdfDictionary> decodeParameters(PdfObject parms, Dereferencer deref, int filterCount) {
        List<PdfDictionary> result = new ArrayList<>();
        if (parms instanceof PdfArray array) {
            for (PdfObject item : array.items()) {
                result.add(deref.deref(item) instanceof PdfDictionary dictionary ? dictionary : PdfDictionary.empty());
            }
        } else if (parms instanceof PdfDictionary dictionary) {
            result.add(dictionary);
        }
        while (result.size() < filterCount) {
            result.add(PdfDictionary.empty());
        }
        return result;
    }

    private byte[] inflate(byte[] input) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(input);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(Math.max(input.length * 4, 64), 1 << 20));
            byte[] chunk = new byte[64 * 1024];
            while (!inflater.finished()) {
                int n = inflater.inflate(chunk);
                if (n == 0) {
                    if (inflater.needsDictionary()) {
                        throw new MalformedPdfException("FlateDecode stream needs a preset dictionary");
                    }
                    if (inflater.needsInput()) {
                        throw new MalformedPdfException("FlateDecode stream is truncated");
                    }
                }
                out.write(chunk, 0, n);
                checkDecodedSize(out.size(), input.length);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new MalformedPdfException("Corrupt FlateDecode stream: " + e.getMessage(), e);
        } finally {
            inflater.end();
        }
    }

    private void checkDecodedSize(long decoded, long encoded) {
        if (decoded > limits.maxDecodedStreamBytes()) {
            throw new PdfReadLimitExceededException("Decoded stream exceeds " + limits.maxDecodedStreamBytes() + " bytes");
        }
        if (decoded > RATIO_FREE_BYTES && decoded > PdfSources.multiply(Math.max(encoded, 1), limits.maxDecompressionRatio())) {
            throw new PdfReadLimitExceededException("Decompression ratio exceeds " + limits.maxDecompressionRatio() + ":1");
        }
    }

    private byte[] predict(byte[] data, PdfDictionary parms, Dereferencer deref) {
        long predictor = integer(parms, "Predictor", 1, deref);
        if (predictor == 1) {
            return data;
        }
        if (predictor != 2 && (predictor < 10 || predictor > 15)) {
            throw new UnsupportedPdfFeatureException("Unknown /Predictor " + predictor);
        }
        long colors = integer(parms, "Colors", 1, deref);
        long bitsPerComponent = integer(parms, "BitsPerComponent", 8, deref);
        long columns = integer(parms, "Columns", 1, deref);
        if (colors < 1 || colors > 32 || columns < 1 || columns > (1 << 24)
                || (bitsPerComponent != 1 && bitsPerComponent != 2 && bitsPerComponent != 4
                && bitsPerComponent != 8 && bitsPerComponent != 16)) {
            throw new MalformedPdfException("Invalid predictor parameters (Colors " + colors + ", BitsPerComponent "
                    + bitsPerComponent + ", Columns " + columns + ")");
        }
        long rowBits = PdfSources.multiply(PdfSources.multiply(colors, bitsPerComponent), columns);
        int rowBytes = PdfSources.toInt((rowBits + 7) / 8, "Predictor row");
        int bytesPerPixel = (int) Math.max(1, (colors * bitsPerComponent + 7) / 8);
        if (predictor == 2) {
            if (bitsPerComponent != 8) {
                throw new UnsupportedPdfFeatureException("TIFF predictor 2 is only supported with 8 bits per component");
            }
            return undoTiff(data, rowBytes, (int) colors);
        }
        return undoPng(data, rowBytes, bytesPerPixel);
    }

    private byte[] undoPng(byte[] data, int rowBytes, int bytesPerPixel) {
        int stride = PdfSources.toInt((long) rowBytes + 1, "Predictor row");
        if (data.length % stride != 0) {
            throw new MalformedPdfException("PNG predictor data is not a whole number of rows");
        }
        int rows = data.length / stride;
        long total = PdfSources.multiply(rows, rowBytes);
        if (total > limits.maxDecodedStreamBytes()) {
            throw new PdfReadLimitExceededException("Decoded stream exceeds " + limits.maxDecodedStreamBytes() + " bytes");
        }
        byte[] out = new byte[(int) total];
        for (int row = 0; row < rows; row++) {
            int in = row * stride;
            int dst = row * rowBytes;
            int prev = dst - rowBytes;
            int tag = data[in] & 0xFF;
            for (int i = 0; i < rowBytes; i++) {
                int x = data[in + 1 + i] & 0xFF;
                int left = i >= bytesPerPixel ? out[dst + i - bytesPerPixel] & 0xFF : 0;
                int up = row > 0 ? out[prev + i] & 0xFF : 0;
                int upLeft = row > 0 && i >= bytesPerPixel ? out[prev + i - bytesPerPixel] & 0xFF : 0;
                int value = switch (tag) {
                    case 0 -> x;
                    case 1 -> x + left;
                    case 2 -> x + up;
                    case 3 -> x + ((left + up) >> 1);
                    case 4 -> x + paeth(left, up, upLeft);
                    default -> throw new MalformedPdfException("Invalid PNG predictor row tag " + tag);
                };
                out[dst + i] = (byte) value;
            }
        }
        return out;
    }

    private static byte[] undoTiff(byte[] data, int rowBytes, int colors) {
        byte[] out = data.clone();
        for (int rowStart = 0; rowStart + rowBytes <= out.length; rowStart += rowBytes) {
            for (int i = colors; i < rowBytes; i++) {
                out[rowStart + i] = (byte) (out[rowStart + i] + out[rowStart + i - colors]);
            }
        }
        return out;
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) {
            return a;
        }
        return pb <= pc ? b : c;
    }

    private static long integer(PdfDictionary parms, String key, long fallback, Dereferencer deref) {
        PdfObject value = deref.deref(parms.get(key));
        if (value == null || value == PdfNull.INSTANCE) {
            return fallback;
        }
        return PdfValues.requireLong(value, "/" + key);
    }
}
