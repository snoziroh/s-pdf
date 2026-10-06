package vn.fisca.pdf.core;

import java.util.List;

public record PdfArray(List<PdfObject> items) implements PdfObject {

    public PdfArray {
        items = List.copyOf(items);
    }

    public static PdfArray of(PdfObject... items) {
        return new PdfArray(List.of(items));
    }

    public static PdfArray ofNumbers(double... numbers) {
        PdfObject[] items = new PdfObject[numbers.length];
        for (int i = 0; i < numbers.length; i++) {
            items[i] = PdfNumber.of(numbers[i]);
        }
        return of(items);
    }

    public int size() {
        return items.size();
    }
}
