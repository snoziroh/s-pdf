package vn.fisca.pdf.backend.pdfbox;

import org.apache.fontbox.ttf.HeaderTable;
import org.apache.fontbox.ttf.NameRecord;
import org.apache.fontbox.ttf.NamingTable;
import org.apache.fontbox.ttf.OS2WindowsMetricsTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import java.nio.file.Path;
import java.io.IOException;
import java.util.Locale;

/** Legacy installed-font discovery only; no font measurement or document handles leave this adapter. */
public final class InstalledFontDiscovery {
    private InstalledFontDiscovery() {}
    public record Face(String family,boolean bold,boolean italic,int weight,int widthClass,String collectionName) {}
    public static java.util.List<Face> scan(Path file) throws IOException {
        var faces=new java.util.ArrayList<Face>();
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ttc")) {
            try (var collection=new TrueTypeCollection(file.toFile())) {
                collection.processAllFonts(font -> index(font,true,faces));
            }
        } else {
            try (var font=new TTFParser(true).parse(new RandomAccessReadBufferedFile(file))) { index(font,false,faces); }
        }
        return faces;
    }
    /** Retains legacy TTC discovery for XLSX/PPTX until their migration; DOCX font measurement never uses this. */
    public static boolean collectionSupports(byte[] bytes,String member,String probe) throws IOException {
        try (var collection=new TrueTypeCollection(new java.io.ByteArrayInputStream(bytes))) {
            var font=collection.getFontByName(member);
            if (font==null) return false;
            var cmap=font.getUnicodeCmapLookup(false);
            return cmap!=null && probe.codePoints().allMatch(cp -> cmap.getGlyphId(cp)!=0);
        }
    }

    private static void index(TrueTypeFont font, boolean collection, java.util.List<Face> faces) throws IOException {
        if (!font.getTableMap().containsKey("glyf")) {
            return;
        }

        OS2WindowsMetricsTable os2 = font.getOS2Windows();
        NamingTable naming = font.getNaming();

        if (naming == null || (os2 != null && !embeddable(os2.getFsType()))) {
            return;
        }

        String family = windowsName(naming, NameRecord.NAME_FONT_FAMILY_NAME);
        String typographicFamily = windowsName(naming, 16);
        String subfamily = windowsName(naming, NameRecord.NAME_FONT_SUB_FAMILY_NAME);
        String style = subfamily == null ? "" : subfamily.toLowerCase(Locale.ROOT);
        int weight = os2 == null ? (style.contains("bold") ? 700 : 400) : os2.getWeightClass();
        int fsSelection = os2 == null ? 0 : os2.getFsSelection();
        HeaderTable header = font.getHeader();
        int macStyle = header == null ? 0 : header.getMacStyle();
        boolean bold = (fsSelection & 0x20) != 0 || (macStyle & 0x1) != 0 || weight >= 600;
        boolean italic = (fsSelection & 0x1) != 0 || (macStyle & 0x2) != 0
                || style.contains("italic") || style.contains("oblique");
        int widthClass = os2 == null ? 5 : os2.getWidthClass();

        for (String name : new String[] {family, typographicFamily}) {
            if (name == null || name.isBlank()) {
                continue;
            }

            faces.add(new Face(name,bold,italic,weight,widthClass,collection ? font.getName() : null));

            if (name.equalsIgnoreCase(typographicFamily)) {
                break;
            }
        }
    }

    /** Mirrors PDFBox: restricted-license and bitmap-only fonts cannot be embedded. */
    private static boolean embeddable(int fsType) {
        return (fsType & 0x000F) != 0x0002 && (fsType & 0x0200) == 0;
    }

    private static String windowsName(NamingTable naming, int nameId) {
        String value = naming.getName(nameId, NameRecord.PLATFORM_WINDOWS,
                NameRecord.ENCODING_WINDOWS_UNICODE_BMP, NameRecord.LANGUAGE_WINDOWS_EN_US);

        if (value == null) {
            value = naming.getName(nameId, NameRecord.PLATFORM_MACINTOSH,
                    NameRecord.ENCODING_MACINTOSH_ROMAN, NameRecord.LANGUAGE_MACINTOSH_ENGLISH);
        }

        return value == null ? null : value.trim();
    }

}
