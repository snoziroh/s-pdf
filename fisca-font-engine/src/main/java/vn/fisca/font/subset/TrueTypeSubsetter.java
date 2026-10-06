package vn.fisca.font.subset;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFaces;
import vn.fisca.font.FontFormatException;
import vn.fisca.font.SfntFont;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Map;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;

/**
 * Builds a smaller TrueType font holding only the glyphs a document uses. The result is a valid, self-contained
 * font; text still reaches it through the PDF's CIDToGIDMap, so no OpenType layout is carried.
 *
 * <p><b>Pipeline.</b> used GIDs (+ GID 0) &rarr; composite closure ({@link GlyphDependencyResolver}) &rarr; new GIDs
 * &rarr; rebuilt tables &rarr; SFNT assembly with checksums.
 *
 * <p><b>New GIDs.</b> Deterministic: the kept glyphs sorted by original GID, numbered 0, 1, 2, ... so .notdef stays 0.
 *
 * <p><b>Tables.</b>
 * <ul>
 *   <li><i>Rebuilt:</i> glyf, loca (long format; head.indexToLocFormat = 1), hmtx (a full pair per glyph; hhea.
 *       numberOfHMetrics = glyph count), cmap (see {@link CmapSubsetBuilder}), name (PostScript name replaced, see
 *       {@link NameSubsetBuilder}), post (format 3.0: no glyph names; italicAngle, underline and fixed-pitch values
 *       kept, memory hints zeroed).</li>
 *   <li><i>Patched copies:</i> head (checkSumAdjustment recomputed, indexToLocFormat = 1; bounding box and dates kept),
 *       hhea (numberOfHMetrics; other metrics kept, they are upper bounds), maxp (numGlyphs; the other version 1.0
 *       limits stay valid upper bounds of the subset), OS/2 (usFirstCharIndex/usLastCharIndex from the cmap;
 *       the Unicode/code-page range bits, xAvgCharWidth and the metrics are kept as the original's, a superset of
 *       what the subset covers).</li>
 *   <li><i>Copied raw:</i> cvt, fpgm, prep, gasp: hinting data that does not refer to glyph IDs.</li>
 *   <li><i>Dropped:</i> every other table. Notably those that refer to GIDs or become stale: GSUB, GPOS, GDEF, kern,
 *       hdmx, LTSH, VDMX, vhea, vmtx, VORG, COLR, CPAL, SVG, sbix, CBDT, CBLC, EBDT, EBLC, DSIG (a signature would
 *       be invalid), variation tables, and Apple/Graphite layout tables. No shaping or kerning is claimed.</li>
 * </ul>
 *
 * <p><b>Limits.</b> Input at most {@link SfntFont#MAX_FONT_BYTES}; composite nesting at most
 * {@value #MAX_COMPOSITE_DEPTH}; components per glyph at most {@value #MAX_COMPONENTS_PER_GLYPH}; output at most
 * {@link SfntFont#MAX_FONT_BYTES}; glyph count at most 65535 (a uint16 in the font). Violations, cycles, bad
 * offsets and truncated data raise {@link FontFormatException}. Instances are immutable and thread-safe.
 */
public final class TrueTypeSubsetter {

    public static final int MAX_COMPOSITE_DEPTH = 32;
    public static final int MAX_COMPONENTS_PER_GLYPH = 512;

    private static final String[] RAW_TABLES = {"cvt ", "fpgm", "prep", "gasp"};

    private final byte[] fontBytes;
    private final SfntFont font;
    private final GlyphSource source;
    private byte[] fontDigest; // lazily computed, benign race: same value

    private TrueTypeSubsetter(byte[] fontBytes, SfntFont font) {
        this.fontBytes = fontBytes;
        this.font = font;
        this.source = new GlyphSource(font);
    }

    /** Parses the font once; the bytes are copied. @throws FontFormatException for unusable data */
    public static TrueTypeSubsetter of(byte[] fontData) {
        byte[] copy = fontData.clone();
        return new TrueTypeSubsetter(copy, SfntFont.parse(copy));
    }

    /** Number of glyphs in the original font. */
    public int originalGlyphCount() {
        return source.numGlyphs();
    }

    /** Subsets with no cmap entries, named after the font's own PostScript name. */
    public TrueTypeSubsetResult subset(Collection<Integer> usedGlyphIds) {
        return subset(usedGlyphIds, Map.of(), defaultBaseName());
    }

    /**
     * @param usedGlyphIds   original GIDs to keep; GID 0 and composite dependencies are added
     * @param codePointToGid code points to map in the subset's cmap, to their ORIGINAL GIDs; those glyphs are kept too
     * @param baseName       name after the {@code ABCDEF+} prefix; ASCII letters, digits, '-', '_' and '.' only
     * @throws IllegalArgumentException for a GID outside the font, a code point outside Unicode or an invalid name
     * @throws FontFormatException      for a font that is malformed or exceeds a limit
     */
    public TrueTypeSubsetResult subset(Collection<Integer> usedGlyphIds, Map<Integer, Integer> codePointToGid,
                                       String baseName) {
        if (!baseName.matches("[A-Za-z0-9_.-]{1,50}")) {
            throw new IllegalArgumentException("Invalid base font name '" + baseName + "'");
        }
        SortedMap<Integer, Integer> codePoints = new TreeMap<>(codePointToGid);
        for (Map.Entry<Integer, Integer> entry : codePoints.entrySet()) {
            int cp = entry.getKey();
            if (cp < 0 || cp > 0x10FFFF || (cp >= 0xD800 && cp <= 0xDFFF)) {
                throw new IllegalArgumentException("Not a Unicode scalar value: " + cp);
            }
        }
        java.util.Set<Integer> requested = new java.util.HashSet<>(usedGlyphIds);
        requested.addAll(codePoints.values());

        SortedSet<Integer> kept = GlyphDependencyResolver.close(source, requested, MAX_COMPOSITE_DEPTH,
                MAX_COMPONENTS_PER_GLYPH);
        Map<Integer, Integer> newIds = new TreeMap<>();
        for (int oldId : kept) {
            newIds.put(oldId, newIds.size());
        }
        int count = kept.size();

        GlyfSubsetBuilder.Result glyfAndLoca = GlyfSubsetBuilder.build(source, kept, newIds,
                MAX_COMPONENTS_PER_GLYPH);

        SortedMap<Integer, Integer> newCodePoints = new TreeMap<>();
        codePoints.forEach((cp, oldId) -> newCodePoints.put(cp, newIds.get(oldId)));

        String tag = tag(kept, codePoints);
        String subsetName = tag + "+" + baseName;

        SortedMap<String, byte[]> tables = new TreeMap<>();
        tables.put("glyf", glyfAndLoca.glyf());
        tables.put("loca", glyfAndLoca.loca());
        tables.put("cmap", CmapSubsetBuilder.build(newCodePoints));
        tables.put("name", NameSubsetBuilder.build(font.hasTable("name") ? font.table("name") : null, subsetName));
        tables.put("post", post());
        tables.put("head", head());
        tables.put("maxp", patched("maxp", 6, data -> putU16(data, 4, count)));
        byte[] hhea = patched("hhea", 36, data -> putU16(data, 34, count));
        tables.put("hhea", hhea);
        int numberOfHMetrics = font.table("hhea").u16At(34);
        tables.put("hmtx", HmtxSubsetBuilder.build(font.table("hmtx"), numberOfHMetrics, source.numGlyphs(), kept));
        if (font.hasTable("OS/2")) {
            int first = 0xFFFF;
            int last = 0xFFFF;
            if (!newCodePoints.isEmpty() && newCodePoints.firstKey() <= 0xFFFF) {
                first = newCodePoints.firstKey();
                last = Math.min(0xFFFF, newCodePoints.lastKey());
            }
            int firstChar = first;
            int lastChar = last;
            tables.put("OS/2", patched("OS/2", 8, data -> {
                if (data.length >= 68) {
                    putU16(data, 64, firstChar);
                    putU16(data, 66, lastChar);
                }
            }));
        }
        for (String raw : RAW_TABLES) {
            if (font.hasTable(raw)) {
                FontDataReader table = font.table(raw);
                tables.put(raw, table.bytes(table.length()));
            }
        }
        return new TrueTypeSubsetResult(SfntSubsetWriter.write(tables), newIds, subsetName, tag);
    }

    private byte[] head() {
        return patched("head", 54, data -> {
            putU16(data, 8, 0); // checkSumAdjustment: written last, by SfntSubsetWriter
            putU16(data, 10, 0);
            putU16(data, 50, 1); // indexToLocFormat: long
        });
    }

    /** 'post' format 3.0: the 16 header bytes after the version (italic angle, underline, fixed pitch) are kept. */
    private byte[] post() {
        ByteBuffer out = ByteBuffer.allocate(32);
        out.putInt(0x00030000);
        if (font.hasTable("post")) {
            FontDataReader original = font.table("post");
            if (original.length() >= 16) {
                out.put(original.slice(4, 12).bytes(12));
            }
        }
        return out.array();
    }

    private byte[] patched(String tag, int minimumLength, java.util.function.Consumer<byte[]> patch) {
        FontDataReader table = font.table(tag);
        if (table.length() < minimumLength) {
            throw new FontFormatException("'" + tag + "' table is " + table.length() + " bytes; at least "
                    + minimumLength + " needed");
        }
        byte[] data = table.bytes(table.length());
        patch.accept(data);
        return data;
    }

    private static void putU16(byte[] data, int at, int value) {
        data[at] = (byte) (value >> 8);
        data[at + 1] = (byte) value;
    }

    private String defaultBaseName() {
        String raw = FontFaces.load(fontBytes).names().postScriptName().replaceAll("[^A-Za-z0-9_.-]", "");
        if (raw.length() > 50) {
            raw = raw.substring(0, 50);
        }
        return raw.isEmpty() ? "EmbeddedFont" : raw;
    }

    /** Six letters A-Z from SHA-256 over the font, the kept GIDs and the cmap entries: same input, same tag. */
    private String tag(SortedSet<Integer> kept, SortedMap<Integer, Integer> codePoints) {
        try {
            if (fontDigest == null) {
                fontDigest = MessageDigest.getInstance("SHA-256").digest(fontBytes);
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(fontDigest);
            ByteBuffer buffer = ByteBuffer.allocate(4);
            for (int glyph : kept) {
                buffer.clear();
                digest.update(buffer.putInt(glyph).array());
            }
            digest.update("cmap".getBytes(StandardCharsets.US_ASCII));
            codePoints.forEach((cp, glyph) -> {
                ByteBuffer pair = ByteBuffer.allocate(8).putInt(cp).putInt(glyph);
                digest.update(pair.array());
            });
            byte[] hash = digest.digest();
            StringBuilder tag = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                tag.append((char) ('A' + (hash[i] & 0xFF) % 26));
            }
            return tag.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }
}
