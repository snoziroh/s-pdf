package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.reader.PdfReadDocument;

/** Lenient accessors for values read from an existing file: wrong types give the fallback instead of failing. */
final class Values {

    private Values() {
    }

    static PdfObject get(PdfReadDocument document, PdfDictionary dictionary, String key) {
        if (dictionary == null) {
            return null;
        }
        PdfObject value = document.resolve(dictionary.get(key));
        return value == PdfNull.INSTANCE ? null : value;
    }

    static PdfDictionary dictionary(PdfReadDocument document, PdfObject object) {
        PdfObject resolved = object == null ? null : document.resolve(object);
        if (resolved instanceof PdfDictionary dictionary) {
            return dictionary;
        }
        if (resolved instanceof PdfStream stream) {
            return stream.dictionary();
        }
        return null;
    }

    static PdfDictionary dictionary(PdfReadDocument document, PdfDictionary dictionary, String key) {
        return dictionary(document, dictionary == null ? null : dictionary.get(key));
    }

    static PdfArray array(PdfReadDocument document, PdfDictionary dictionary, String key) {
        return get(document, dictionary, key) instanceof PdfArray array ? array : null;
    }

    static String name(PdfReadDocument document, PdfDictionary dictionary, String key) {
        return get(document, dictionary, key) instanceof PdfName name ? name.value() : null;
    }

    static double number(PdfReadDocument document, PdfDictionary dictionary, String key, double fallback) {
        return number(get(document, dictionary, key), fallback);
    }

    static double number(PdfObject object, double fallback) {
        return object instanceof PdfNumber number ? number.value().doubleValue() : fallback;
    }

    static double number(PdfReadDocument document, PdfObject object, double fallback) {
        return number(object == null ? null : document.resolve(object), fallback);
    }

    static byte[] string(PdfObject object) {
        return object instanceof PdfString string ? string.bytes() : null;
    }

    static double[] numbers(PdfReadDocument document, PdfArray array) {
        if (array == null) {
            return null;
        }
        double[] values = new double[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = number(document, array.items().get(i), 0);
        }
        return values;
    }

    static Matrix matrix(PdfReadDocument document, PdfArray array, Matrix fallback) {
        double[] v = numbers(document, array);
        if (v == null || v.length != 6) {
            return fallback;
        }
        return new Matrix(v[0], v[1], v[2], v[3], v[4], v[5]);
    }
}
