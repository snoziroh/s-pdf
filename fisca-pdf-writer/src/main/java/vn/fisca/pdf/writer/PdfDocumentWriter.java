package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;

/**
 * Assembles a document: catalog, flat page tree, pages, content streams and shared resources, then hands the
 * numbered objects to {@link PdfFileWriter}. Object numbers follow creation order, so identical calls give identical
 * bytes. Not thread-safe.
 */
public final class PdfDocumentWriter {

    private static final String PRODUCER = "Fisca PDF Writer";

    private final boolean compress;
    /** Index i holds object number i + 1; slots 0 and 1 are the catalog and the page tree, filled on write. */
    private final List<PdfObject> objects = new ArrayList<>();
    private final List<PdfPageBuilder> pages = new ArrayList<>();
    private final Map<String, PdfIndirectReference> standardFonts = new HashMap<>();

    /** @param compress Flate-compress content streams; off keeps them readable for tests and debugging */
    public PdfDocumentWriter(boolean compress) {
        this.compress = compress;
        objects.add(null);
        objects.add(null);
    }

    public PdfIndirectReference addObject(PdfObject object) {
        objects.add(object);
        return new PdfIndirectReference(objects.size());
    }

    /** A Type1 standard-14 font object with WinAnsi encoding, shared by every page that uses it. */
    public PdfIndirectReference addStandardFont(String baseFont) {
        return standardFonts.computeIfAbsent(baseFont, name -> addObject(PdfDictionary.builder()
                .putName("Type", "Font")
                .putName("Subtype", "Type1")
                .putName("BaseFont", name)
                .putName("Encoding", "WinAnsiEncoding")
                .build()));
    }

    /** An 8-bit DeviceRGB image XObject; {@code rgb} is width * height * 3 bytes, top row first. */
    public PdfIndirectReference addRgbImage(int width, int height, byte[] rgb) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Image size must be positive: " + width + "x" + height);
        }
        if ((long) width * height * 3 != rgb.length) {
            throw new IllegalArgumentException(
                    "Expected %d RGB bytes for %dx%d but got %d".formatted((long) width * height * 3, width, height,
                            rgb.length));
        }
        PdfDictionary dictionary = PdfDictionary.builder()
                .putName("Type", "XObject")
                .putName("Subtype", "Image")
                .putInt("Width", width)
                .putInt("Height", height)
                .putName("ColorSpace", "DeviceRGB")
                .putInt("BitsPerComponent", 8)
                .putName("Filter", "FlateDecode")
                .build();
        return addObject(PdfStream.of(dictionary, deflate(rgb)));
    }

    public PdfPageBuilder addPage(double width, double height) {
        if (!(width > 0) || !(height > 0) || !Double.isFinite(width) || !Double.isFinite(height)) {
            throw new IllegalArgumentException("Page size must be positive and finite: " + width + "x" + height);
        }
        PdfPageBuilder page = new PdfPageBuilder(width, height);
        pages.add(page);
        return page;
    }

    public int pageCount() {
        return pages.size();
    }

    /** Writes the file. May be called again after further drawing; each call serializes the current state. */
    public void write(OutputStream out) {
        if (pages.isEmpty()) {
            throw new IllegalStateException("A PDF document needs at least one page");
        }
        List<PdfObject> body = new ArrayList<>(objects);
        List<PdfObject> kids = new ArrayList<>();
        PdfIndirectReference pagesRef = new PdfIndirectReference(2);
        for (PdfPageBuilder page : pages) {
            body.add(contentStream(page.content().toByteArray()));
            PdfIndirectReference content = new PdfIndirectReference(body.size());
            body.add(pageDictionary(page, pagesRef, content));
            kids.add(new PdfIndirectReference(body.size()));
        }
        body.add(PdfDictionary.builder()
                .put("Producer", PdfString.ofLatin1(PRODUCER))
                .build());
        PdfIndirectReference info = new PdfIndirectReference(body.size());
        body.set(0, PdfDictionary.builder()
                .putName("Type", "Catalog")
                .put("Pages", pagesRef)
                .build());
        body.set(1, PdfDictionary.builder()
                .putName("Type", "Pages")
                .put("Kids", new PdfArray(kids))
                .putInt("Count", pages.size())
                .build());

        List<PdfIndirectObject> numbered = new ArrayList<>(body.size());
        for (int i = 0; i < body.size(); i++) {
            numbered.add(new PdfIndirectObject(new PdfIndirectReference(i + 1), body.get(i)));
        }
        try {
            PdfFileWriter.write(numbered, new PdfIndirectReference(1), info, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private PdfDictionary pageDictionary(PdfPageBuilder page, PdfIndirectReference parent,
                                         PdfIndirectReference content) {
        PdfDictionary.Builder resources = PdfDictionary.builder();
        if (!page.fonts().isEmpty()) {
            resources.put("Font", resourceDictionary(page.fonts()));
        }
        if (!page.images().isEmpty()) {
            resources.put("XObject", resourceDictionary(page.images()));
        }
        return PdfDictionary.builder()
                .putName("Type", "Page")
                .put("Parent", parent)
                .put("MediaBox", PdfArray.ofNumbers(0, 0, page.width(), page.height()))
                .put("Resources", resources.build())
                .put("Contents", content)
                .build();
    }

    private static PdfDictionary resourceDictionary(Map<PdfIndirectReference, PdfName> used) {
        PdfDictionary.Builder builder = PdfDictionary.builder();
        used.forEach((reference, name) -> builder.put(name, reference));
        return builder.build();
    }

    private PdfStream contentStream(byte[] content) {
        if (!compress) {
            return PdfStream.of(PdfDictionary.empty(), content);
        }
        return PdfStream.of(PdfDictionary.builder().putName("Filter", "FlateDecode").build(), deflate(content));
    }

    private static byte[] deflate(byte[] data) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(buffer)) {
            deflater.write(data);
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return buffer.toByteArray();
    }
}
