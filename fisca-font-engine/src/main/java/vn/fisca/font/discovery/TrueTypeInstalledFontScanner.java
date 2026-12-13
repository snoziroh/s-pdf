package vn.fisca.font.discovery;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Indexes standalone OpenType fonts, TrueType ('glyf') or CFF ('CFF ') outlines, from their name, OS/2 and head
 * tables only; outlines are never parsed and the whole file is never read. CFF2 (variable) fonts, files without a name
 * table, or whose OS/2 embedding flags
 * forbid embedding yield no faces. TrueType collections ({@code .ttc}) belong to {@link TrueTypeCollectionScanner}, which
 * reuses {@link #identify}.
 */
public final class TrueTypeInstalledFontScanner implements InstalledFontScanner {

    private static final int MAX_TABLES = 512;
    private static final int MAX_NAME_BYTES = 4 * 1024 * 1024;
    private static final int PLATFORM_MAC = 1;
    private static final int PLATFORM_WINDOWS = 3;
    private static final int LANGUAGE_WINDOWS_EN_US = 0x409;

    @Override
    public boolean accepts(Path file) {
        return !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ttc");
    }

    @Override
    public List<InstalledFontFace> scan(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            return identify(channel, 0, channel.size(), -1);
        }
    }

    /**
     * The faces of the SFNT whose offset table starts at {@code base}: 0 for a standalone file, a member offset inside a
     * collection ({@code member} is then its index, else -1). Table offsets are absolute in the file either way.
     */
    static List<InstalledFontFace> identify(FileChannel channel, long base, long size, int member) throws IOException {
        ByteBuffer header = read(channel, base, 12, size);
        long scaler = header.getInt(0) & 0xFFFFFFFFL;
        // 1.0, "true" or "OTTO" (CFF outlines); "ttcf" is a collection
        if (scaler != 0x00010000L && scaler != 0x74727565L && scaler != 0x4F54544FL) {
            return List.of();
        }
        int count = header.getShort(4) & 0xFFFF;
        if (count == 0 || count > MAX_TABLES) {
            return List.of();
        }
        ByteBuffer directory = read(channel, base + 12, count * 16, size);
        Map<String, long[]> tables = new HashMap<>();
        for (int i = 0; i < count; i++) {
            String tag = new String(directory.array(), i * 16, 4, StandardCharsets.ISO_8859_1);
            tables.putIfAbsent(tag, new long[] {directory.getInt(i * 16 + 8) & 0xFFFFFFFFL,
                    directory.getInt(i * 16 + 12) & 0xFFFFFFFFL});
        }
        if (!(tables.containsKey("glyf") || tables.containsKey("CFF ")) || !tables.containsKey("name")) {
            return List.of();
        }
        ByteBuffer os2 = table(channel, tables, "OS/2", 96, size);
        if (os2 != null && os2.limit() >= 10 && !embeddable(os2.getShort(8) & 0xFFFF)) {
            return List.of();
        }
        ByteBuffer name = table(channel, tables, "name", MAX_NAME_BYTES, size);
        Names names = new Names(name);
        String family = names.windows(1);
        String typographic = names.windows(16);
        String subfamily = names.windows(2);
        String style = subfamily == null ? "" : subfamily.toLowerCase(Locale.ROOT);
        int weight = os2 != null && os2.limit() >= 6 ? os2.getShort(4) & 0xFFFF : style.contains("bold") ? 700 : 400;
        int fsSelection = os2 != null && os2.limit() >= 64 ? os2.getShort(62) & 0xFFFF : 0;
        ByteBuffer head = table(channel, tables, "head", 54, size);
        int macStyle = head != null && head.limit() >= 46 ? head.getShort(44) & 0xFFFF : 0;
        boolean bold = (fsSelection & 0x20) != 0 || (macStyle & 0x1) != 0 || weight >= 600;
        boolean italic = (fsSelection & 0x1) != 0 || (macStyle & 0x2) != 0
                || style.contains("italic") || style.contains("oblique");
        int widthClass = os2 != null && os2.limit() >= 8 ? os2.getShort(6) & 0xFFFF : 5;

        String collectionName = null;
        if (member >= 0) {
            String postScript = names.windows(6);
            collectionName = postScript == null || postScript.isBlank() ? "#" + member : postScript;
        }
        List<InstalledFontFace> faces = new ArrayList<>();
        for (String candidate : new String[] {family, typographic}) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            faces.add(new InstalledFontFace(candidate, bold, italic, weight, widthClass, collectionName));
            if (candidate.equalsIgnoreCase(typographic)) {
                break;
            }
        }
        return faces;
    }

    /** Restricted-license and bitmap-only fonts cannot be embedded. */
    private static boolean embeddable(int fsType) {
        return (fsType & 0x000F) != 0x0002 && (fsType & 0x0200) == 0;
    }

    private static ByteBuffer table(FileChannel channel, Map<String, long[]> tables, String tag, int maxBytes,
                                    long size) throws IOException {
        long[] entry = tables.get(tag);
        if (entry == null) {
            return null;
        }
        return read(channel, entry[0], (int) Math.min(entry[1], maxBytes), size);
    }

    private static ByteBuffer read(FileChannel channel, long offset, int length, long size) throws IOException {
        if (offset + length > size) {
            throw new IOException("Font data lies beyond the end of the file");
        }
        ByteBuffer buffer = ByteBuffer.wrap(new byte[length]);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, offset + buffer.position()) < 0) {
                throw new IOException("Unexpected end of font file");
            }
        }
        return buffer;
    }

    /** Windows English (3,1,0x409) name, else Macintosh Roman English (1,0,0), trimmed; null when absent. */
    private static final class Names {

        private final ByteBuffer table;
        private final int count;
        private final int stringOffset;

        Names(ByteBuffer table) throws IOException {
            this.table = table;
            if (table.limit() < 6) {
                throw new IOException("name table is too short");
            }
            this.count = table.getShort(2) & 0xFFFF;
            this.stringOffset = table.getShort(4) & 0xFFFF;
        }

        String windows(int nameId) {
            String value = find(nameId, PLATFORM_WINDOWS, 1, LANGUAGE_WINDOWS_EN_US, StandardCharsets.UTF_16BE);
            if (value == null) {
                value = find(nameId, PLATFORM_MAC, 0, 0, StandardCharsets.ISO_8859_1);
            }
            return value == null ? null : value.trim();
        }

        private String find(int nameId, int platform, int encoding, int language, Charset charset) {
            for (int i = 0; i < count && 6 + (i + 1) * 12 <= table.limit(); i++) {
                int at = 6 + i * 12;
                if ((table.getShort(at) & 0xFFFF) == platform && (table.getShort(at + 2) & 0xFFFF) == encoding
                        && (table.getShort(at + 4) & 0xFFFF) == language && (table.getShort(at + 6) & 0xFFFF) == nameId) {
                    int length = table.getShort(at + 8) & 0xFFFF;
                    int start = stringOffset + (table.getShort(at + 10) & 0xFFFF);
                    if (start + length <= table.limit()) {
                        return new String(table.array(), start, length, charset);
                    }
                }
            }
            return null;
        }
    }
}
