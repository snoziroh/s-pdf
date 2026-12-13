package vn.fisca.font.cff;

import vn.fisca.font.FontFormatException;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a CID-keyed CFF holding only chosen glyphs, as a PDF CIDFontType0 embeds it (FontFile3 /CIDFontType0C).
 * Glyph {@code i} of the result is glyph {@code glyphs.get(i)} of the source and has CID {@code i} (an identity
 * charset), so a PDF can address it with Identity-H codes and needs no CIDToGIDMap. A name-keyed source becomes a
 * CID-keyed font with a single Font DICT; a CID-keyed source keeps only the Font DICTs its chosen glyphs use.
 *
 * <p>Subroutines keep their numbers, so charstrings are copied byte for byte; a subroutine none of the chosen glyphs
 * calls is replaced by a bare {@code return}. When a glyph's charstring cannot be scanned, every subroutine it could
 * reach is kept.</p>
 */
public final class CffSubsetter {

    private static final byte[] RETURN = {11};
    private static final int SID_ADOBE = 391;
    private static final int SID_IDENTITY = 392;

    private CffSubsetter() {
    }

    /** The subset font program; {@code glyphs} lists source glyph ids in CID order and should start with 0. */
    public static byte[] subset(CffFont font, List<Integer> glyphs, String fontName) {
        if (glyphs.isEmpty() || glyphs.size() > 0xFFFF) {
            throw new IllegalArgumentException("A CFF subset holds 1..65535 glyphs, not " + glyphs.size());
        }
        int sourceFonts = font.subFonts().size();
        BitSet usedGlobal = new BitSet();
        BitSet[] usedLocal = new BitSet[sourceFonts];
        Map<Integer, Integer> fdMap = new HashMap<>();
        List<Integer> keptFds = new ArrayList<>();
        int[] newFdSelect = new int[glyphs.size()];
        List<byte[]> charStrings = new ArrayList<>(glyphs.size());

        for (int i = 0; i < glyphs.size(); i++) {
            int glyph = glyphs.get(i);
            if (glyph < 0 || glyph >= font.glyphCount()) {
                throw new IllegalArgumentException("Glyph " + glyph + " outside 0.." + (font.glyphCount() - 1));
            }
            int fd = font.fontIndex(glyph);
            Integer newFd = fdMap.get(fd);
            if (newFd == null) {
                newFd = keptFds.size();
                fdMap.put(fd, newFd);
                keptFds.add(fd);
                usedLocal[fd] = new BitSet();
            }
            newFdSelect[i] = newFd;
            charStrings.add(font.charStrings().bytes(glyph));
            try {
                Type2CharStringScanner.Result result = font.scan(glyph);
                usedGlobal.or(result.globalSubrs());
                usedLocal[fd].or(result.localSubrs());
            } catch (FontFormatException unreadable) {
                usedGlobal.set(0, font.globalSubrs().count());
                usedLocal[fd].set(0, font.subFonts().get(fd).localSubrs().count());
            }
        }

        byte[] header = {1, 0, 4, 4};
        byte[] nameIndex = CffIndex.write(List.of(fontName.getBytes(StandardCharsets.ISO_8859_1)));
        byte[] stringIndex = CffIndex.write(List.of("Adobe".getBytes(StandardCharsets.ISO_8859_1),
                "Identity".getBytes(StandardCharsets.ISO_8859_1)));
        byte[] globalSubrIndex = CffIndex.write(subrs(font.globalSubrs(), usedGlobal));
        byte[] charset = charset(glyphs.size());
        byte[] fdSelect = fdSelect(newFdSelect);
        byte[] charStringIndex = CffIndex.write(charStrings);

        // Private DICTs and local subroutines of the kept Font DICTs, each Private followed by its Subrs.
        List<byte[]> privates = new ArrayList<>();
        List<byte[]> localSubrIndexes = new ArrayList<>();
        for (int fd : keptFds) {
            CffFont.SubFont sub = font.subFonts().get(fd);
            byte[] locals = sub.localSubrs().count() == 0 ? new byte[0]
                    : CffIndex.write(subrs(sub.localSubrs(), usedLocal[fd]));
            privates.add(privateDict(sub, locals.length > 0));
            localSubrIndexes.add(locals);
        }

        // Every offset is written in the fixed 5-byte form, so sizes do not depend on the values: lay out with zeros,
        // then write again with the real offsets.
        byte[] topIndex = CffIndex.write(List.of(topDict(font, glyphs.size(), 0, 0, 0, 0)));
        int charsetAt = header.length + nameIndex.length + topIndex.length + stringIndex.length
                + globalSubrIndex.length;
        int fdSelectAt = charsetAt + charset.length;
        int charStringsAt = fdSelectAt + fdSelect.length;
        int fdArrayAt = charStringsAt + charStringIndex.length;
        List<byte[]> fontDicts = new ArrayList<>();
        for (int i = 0; i < keptFds.size(); i++) {
            fontDicts.add(fontDict(font.subFonts().get(keptFds.get(i)), 0, 0));
        }
        int privateAt = fdArrayAt + CffIndex.write(fontDicts).length;
        fontDicts.clear();
        int at = privateAt;
        for (int i = 0; i < keptFds.size(); i++) {
            fontDicts.add(fontDict(font.subFonts().get(keptFds.get(i)), privates.get(i).length, at));
            at += privates.get(i).length + localSubrIndexes.get(i).length;
        }
        byte[] fdArray = CffIndex.write(fontDicts);
        topIndex = CffIndex.write(List.of(topDict(font, glyphs.size(), charsetAt, fdSelectAt, charStringsAt,
                fdArrayAt)));

        ByteArrayOutputStream out = new ByteArrayOutputStream(at);
        out.writeBytes(header);
        out.writeBytes(nameIndex);
        out.writeBytes(topIndex);
        out.writeBytes(stringIndex);
        out.writeBytes(globalSubrIndex);
        out.writeBytes(charset);
        out.writeBytes(fdSelect);
        out.writeBytes(charStringIndex);
        out.writeBytes(fdArray);
        for (int i = 0; i < privates.size(); i++) {
            out.writeBytes(privates.get(i));
            out.writeBytes(localSubrIndexes.get(i));
        }
        if (out.size() != at) {
            throw new IllegalStateException("CFF subset layout is inconsistent: " + out.size() + " != " + at);
        }
        return out.toByteArray();
    }

    private static List<byte[]> subrs(CffIndex source, BitSet used) {
        List<byte[]> items = new ArrayList<>(source.count());
        for (int i = 0; i < source.count(); i++) {
            items.add(used.get(i) ? source.bytes(i) : RETURN);
        }
        return items;
    }

    private static byte[] topDict(CffFont font, int glyphCount, int charset, int fdSelect, int charStrings,
                                  int fdArray) {
        CffDict.Writer writer = new CffDict.Writer();
        writer.ints(CffDict.ROS, SID_ADOBE, SID_IDENTITY, 0);
        CffDict top = font.top();
        for (int op : new int[] {CffDict.FONT_BBOX, 1201, 1202, 1203, 1204, 1205, 1208, CffDict.FONT_MATRIX}) {
            if (top.has(op)) {
                writer.copy(op, top.get(op));
            }
        }
        writer.ints(CffDict.CID_COUNT, glyphCount);
        writer.fixedInts(CffDict.CHARSET, charset);
        writer.fixedInts(CffDict.FD_SELECT, fdSelect);
        writer.fixedInts(CffDict.CHAR_STRINGS, charStrings);
        writer.fixedInts(CffDict.FD_ARRAY, fdArray);
        return writer.toByteArray();
    }

    private static byte[] fontDict(CffFont.SubFont sub, int privateSize, int privateOffset) {
        CffDict.Writer writer = new CffDict.Writer();
        if (sub.fontDict() != null && sub.fontDict().has(CffDict.FONT_MATRIX)) {
            writer.copy(CffDict.FONT_MATRIX, sub.fontDict().get(CffDict.FONT_MATRIX));
        }
        writer.fixedInts(CffDict.PRIVATE, privateSize, privateOffset);
        return writer.toByteArray();
    }

    /** The source Private DICT without its Subrs entry, plus a Subrs entry pointing just past itself. */
    private static byte[] privateDict(CffFont.SubFont sub, boolean hasSubrs) {
        CffDict.Writer writer = new CffDict.Writer();
        sub.privateDict().entries().forEach((op, entry) -> {
            if (op != CffDict.SUBRS) {
                writer.copy(op, entry);
            }
        });
        byte[] withoutSubrs = writer.toByteArray();
        if (!hasSubrs) {
            return withoutSubrs;
        }
        return writer.fixedInts(CffDict.SUBRS, withoutSubrs.length + 6).toByteArray();
    }

    private static byte[] charset(int glyphCount) {
        if (glyphCount < 2) {
            return new byte[] {0};
        }
        int left = glyphCount - 2;
        return new byte[] {2, 0, 1, (byte) (left >> 8), (byte) left};
    }

    private static byte[] fdSelect(int[] select) {
        ByteArrayOutputStream ranges = new ByteArrayOutputStream();
        int count = 0;
        for (int glyph = 0; glyph < select.length; glyph++) {
            if (glyph == 0 || select[glyph] != select[glyph - 1]) {
                ranges.write(glyph >> 8);
                ranges.write(glyph);
                ranges.write(select[glyph]);
                count++;
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(3);
        out.write(count >> 8);
        out.write(count);
        out.writeBytes(ranges.toByteArray());
        out.write(select.length >> 8);
        out.write(select.length);
        return out.toByteArray();
    }
}
