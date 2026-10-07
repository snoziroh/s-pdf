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
 * Applies a stream's /Filter chain. Only FlateDecode (with PNG predictors 10-15, or none) is decoded; every other
 * filter is recognized by name and rejected with {@link UnsupportedPdfFilterException} so stored bytes can never be
 * mistaken for decoded ones.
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
        PdfDictionary dictionary = stream.dictionary();
        List<String> filters = filterNames(deref.deref(dictionary.get("Filter")), deref);
        List<PdfDictionary> parameters = decodeParameters(deref.deref(dictionary.get("DecodeParms")), deref, filters.size());
        byte[] data = stream.data();
        for (int i = 0; i < filters.size(); i++) {
            String filter = filters.get(i);
            if (!"FlateDecode".equals(filter) && !"Fl".equals(filter)) {
                throw new UnsupportedPdfFilterException(RECOGNIZED.contains(filter)
                        ? "Stream filter /" + filter + " is recognized but not supported yet"
                        : "Unknown stream filter /" + filter);
            }
            data = predict(inflate(data), parameters.get(i), deref);
        }
        return data;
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
        if (predictor == 2) {
            throw new UnsupportedPdfFeatureException("TIFF predictor 2 is not supported yet");
        }
        if (predictor < 10 || predictor > 15) {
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
