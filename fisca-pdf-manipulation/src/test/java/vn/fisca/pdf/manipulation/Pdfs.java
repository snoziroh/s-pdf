package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.reader.PdfPageView;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Small helpers shared by the tests: running operations on byte arrays and inspecting results with Fisca's reader. */
final class Pdfs {

    private Pdfs() {
    }

    /** A document of {@code count} pages; page i draws a line whose length encodes {@code tag} and i. */
    static byte[] pages(int count, int tag) {
        TestPdf pdf = TestPdf.create();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < count; i++) {
            int page = 3 + 2 * i;
            kids.append(page).append(" 0 R ");
            pdf.obj(page, "<< /Type /Page /Parent 2 0 R /Contents " + (page + 1) + " 0 R >>");
            pdf.stream(page + 1, "", TestPdf.latin1("0 0 m " + tag + " " + (i + 10) + " l S"));
        }
        pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
        pdf.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count " + count + " /MediaBox [0 0 200 300] >>");
        return pdf.classic("/Root 1 0 R");
    }

    /** One page whose resources, annotations etc. are given as raw object bodies; page = 3, content = 4. */
    static TestPdf onePage(String pageEntries) {
        return TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 200 300] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents 4 0 R " + pageEntries + " >>")
                .stream(4, "", TestPdf.latin1("0 0 m 50 50 l S"));
    }

    /** One page per entry string (MediaBox, CropBox, Rotate, UserUnit...), none with content or resources. */
    static byte[] geometry(String... pageEntries) {
        TestPdf pdf = TestPdf.create().obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageEntries.length; i++) {
            kids.append(3 + i).append(" 0 R ");
            pdf.obj(3 + i, "<< /Type /Page /Parent 2 0 R " + pageEntries[i] + " >>");
        }
        pdf.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count " + pageEntries.length + " >>");
        return pdf.classic("/Root 1 0 R");
    }

    static byte[] run(Op operation) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        operation.accept(out);
        return out.toByteArray();
    }

    @FunctionalInterface
    interface Op {
        void accept(ByteArrayOutputStream out);
    }

    /** The decoded content of every page, content streams joined. */
    static List<String> contents(byte[] pdf) {
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            List<String> result = new ArrayList<>();
            for (PdfPageView page : document.pages()) {
                StringBuilder text = new StringBuilder();
                for (PdfStream stream : page.contentStreams()) {
                    text.append(new String(document.decode(stream), StandardCharsets.ISO_8859_1));
                }
                result.add(text.toString());
            }
            return result;
        }
    }

    /** Every object of a file (by number 1..Size-1) satisfying {@code test}. */
    static int count(PdfReadDocument document, Predicate<PdfObject> test) {
        int size = ((vn.fisca.pdf.core.PdfNumber) document.trailer().get("Size")).value().intValue();
        int found = 0;
        for (int n = 1; n < size; n++) {
            if (test.test(document.resolve(new PdfIndirectReference(n)))) {
                found++;
            }
        }
        return found;
    }

    static boolean hasType(PdfObject object, String type) {
        PdfDictionary dictionary = object instanceof PdfStream stream ? stream.dictionary()
                : object instanceof PdfDictionary d ? d : null;
        return dictionary != null && PdfName.of(type).equals(dictionary.get("Type"));
    }

    static boolean hasSubtype(PdfObject object, String subtype) {
        PdfDictionary dictionary = object instanceof PdfStream stream ? stream.dictionary()
                : object instanceof PdfDictionary d ? d : null;
        return dictionary != null && PdfName.of(subtype).equals(dictionary.get("Subtype"));
    }
}
