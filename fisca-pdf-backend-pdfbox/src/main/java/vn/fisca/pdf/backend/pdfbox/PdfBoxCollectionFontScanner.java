package vn.fisca.pdf.backend.pdfbox;

import vn.fisca.font.discovery.InstalledFontFace;
import vn.fisca.font.discovery.InstalledFontScanner;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Optional scanner for TrueType collections (.ttc), which the font engine cannot parse. Without this module on the
 * classpath collections are simply not indexed; standalone fonts never go through PDFBox.
 */
public final class PdfBoxCollectionFontScanner implements InstalledFontScanner {

    @Override
    public boolean accepts(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ttc");
    }

    @Override
    public List<InstalledFontFace> scan(Path file) throws IOException {
        return InstalledFontDiscovery.scan(file).stream()
                .map(face -> new InstalledFontFace(face.family(), face.bold(), face.italic(), face.weight(),
                        face.widthClass(), face.collectionName()))
                .toList();
    }

    @Override
    public boolean collectionCovers(byte[] collection, String member, String probe) throws IOException {
        return InstalledFontDiscovery.collectionSupports(collection, member, probe);
    }
}
