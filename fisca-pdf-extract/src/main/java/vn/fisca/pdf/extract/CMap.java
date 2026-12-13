package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.reader.PdfContentOperation;
import vn.fisca.pdf.reader.PdfContentParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A character map as embedded in PDF files (Adobe technical note 5014 / 5099): code space ranges, code to CID
 * mappings (for a Type 0 font's /Encoding) and code to Unicode mappings (for a /ToUnicode stream). Only the
 * predefined Identity-H and Identity-V maps are known by name; other predefined CMaps fall back to two-byte
 * identity codes.
 */
final class CMap {

    /** Cap on the entries one bfrange or cidrange may add, so a hostile range cannot exhaust memory. */
    static final int MAX_RANGE_ENTRIES = 65_536;
    /** Cap on all entries of one map. */
    static final int MAX_ENTRIES = 1_000_000;

    private record CodespaceRange(int length, int[] low, int[] high) {
        boolean matches(byte[] data, int offset) {
            if (offset + length > data.length) {
                return false;
            }
            for (int i = 0; i < length; i++) {
                int b = data[offset + i] & 0xFF;
                if (b < low[i] || b > high[i]) {
                    return false;
                }
            }
            return true;
        }
    }

    private record CidRange(int length, long from, long to, int cid) {
    }

    /** A code read from a string: its numeric value and byte length. */
    record Code(int value, int length) {
    }

    private final List<CodespaceRange> codespaces = new ArrayList<>();
    private final Map<Long, Integer> cids = new HashMap<>();
    private final List<CidRange> cidRanges = new ArrayList<>();
    private final Map<Long, String> unicode = new HashMap<>();
    private boolean identity;
    private boolean vertical;
    private int entries;

    private CMap() {
    }

    static CMap identity(boolean vertical) {
        CMap map = new CMap();
        map.identity = true;
        map.vertical = vertical;
        map.codespaces.add(new CodespaceRange(2, new int[]{0, 0}, new int[]{0xFF, 0xFF}));
        return map;
    }

    /** A predefined CMap by name: Identity-H/V exactly, anything else as two-byte identity (vertical by suffix). */
    static CMap predefined(String name) {
        return identity(name != null && name.endsWith("-V"));
    }

    /** Parses an embedded CMap or ToUnicode stream; malformed parts are skipped. */
    static CMap parse(byte[] data) {
        CMap map = new CMap();
        PdfContentParser parser = new PdfContentParser(data);
        PdfContentOperation operation;
        while ((operation = parser.next()) != null) {
            List<PdfObject> ops = operation.operands();
            switch (operation.operator()) {
                case "endcodespacerange" -> {
                    for (int i = 0; i + 1 < ops.size(); i += 2) {
                        map.addCodespace(ops.get(i), ops.get(i + 1));
                    }
                }
                case "endcidchar" -> {
                    for (int i = 0; i + 1 < ops.size(); i += 2) {
                        if (ops.get(i) instanceof PdfString code && ops.get(i + 1) instanceof PdfNumber cid) {
                            map.putCid(key(code.bytes()), cid.value().intValue());
                        }
                    }
                }
                case "endcidrange" -> {
                    for (int i = 0; i + 2 < ops.size(); i += 3) {
                        if (ops.get(i) instanceof PdfString from && ops.get(i + 1) instanceof PdfString to
                                && ops.get(i + 2) instanceof PdfNumber cid && from.length() == to.length()) {
                            map.cidRanges.add(new CidRange(from.length(), value(from.bytes()), value(to.bytes()),
                                    cid.value().intValue()));
                        }
                    }
                }
                case "endbfchar" -> {
                    for (int i = 0; i + 1 < ops.size(); i += 2) {
                        if (ops.get(i) instanceof PdfString code) {
                            String text = destination(ops.get(i + 1));
                            if (text != null) {
                                map.putUnicode(key(code.bytes()), text);
                            }
                        }
                    }
                }
                case "endbfrange" -> {
                    for (int i = 0; i + 2 < ops.size(); i += 3) {
                        map.addBfRange(ops.get(i), ops.get(i + 1), ops.get(i + 2));
                    }
                }
                case "usecmap" -> {
                    if (!ops.isEmpty() && ops.get(0) instanceof PdfName name
                            && name.value().startsWith("Identity")) {
                        map.identity = true;
                        map.vertical = name.value().endsWith("-V");
                    }
                }
                case "def" -> {
                    if (ops.size() == 2 && ops.get(0) instanceof PdfName key && key.value().equals("WMode")
                            && ops.get(1) instanceof PdfNumber mode) {
                        map.vertical = mode.value().intValue() == 1;
                    }
                }
                default -> {
                }
            }
        }
        if (map.codespaces.isEmpty() && map.identity) {
            map.codespaces.add(new CodespaceRange(2, new int[]{0, 0}, new int[]{0xFF, 0xFF}));
        }
        return map;
    }

    boolean isVertical() {
        return vertical;
    }

    boolean hasUnicode() {
        return !unicode.isEmpty();
    }

    /** Reads the next code at {@code offset}; an unmatched byte sequence is read with the shortest code length. */
    Code read(byte[] data, int offset) {
        for (CodespaceRange range : codespaces) {
            if (range.matches(data, offset)) {
                return new Code((int) value(data, offset, range.length()), range.length());
            }
        }
        int length = 1;
        if (!codespaces.isEmpty()) {
            length = Integer.MAX_VALUE;
            for (CodespaceRange range : codespaces) {
                length = Math.min(length, range.length());
            }
        }
        length = Math.max(1, Math.min(length, data.length - offset));
        return new Code((int) value(data, offset, length), length);
    }

    /** The CID for a code: explicit mappings first, then identity when the map is (or uses) Identity, else 0. */
    int cid(Code code) {
        Integer explicit = cids.get(key(code.value(), code.length()));
        if (explicit != null) {
            return explicit;
        }
        for (CidRange range : cidRanges) {
            if (range.length() == code.length() && code.value() >= range.from() && code.value() <= range.to()) {
                return (int) (range.cid() + (code.value() - range.from()));
            }
        }
        return identity || (cids.isEmpty() && cidRanges.isEmpty()) ? code.value() : 0;
    }

    /** The Unicode text mapped for a code, or {@code null}. */
    String unicode(Code code) {
        String text = unicode.get(key(code.value(), code.length()));
        if (text == null && code.length() != 1) {
            // Some producers write one-byte ToUnicode keys for two-byte codes (and vice versa).
            text = unicode.get(key(code.value(), code.length() == 2 ? 1 : 2));
        }
        return text;
    }

    private void addCodespace(PdfObject low, PdfObject high) {
        if (low instanceof PdfString lo && high instanceof PdfString hi && lo.length() == hi.length()
                && lo.length() >= 1 && lo.length() <= 4) {
            int[] l = new int[lo.length()];
            int[] h = new int[lo.length()];
            for (int i = 0; i < l.length; i++) {
                l[i] = lo.bytes()[i] & 0xFF;
                h[i] = hi.bytes()[i] & 0xFF;
            }
            codespaces.add(new CodespaceRange(l.length, l, h));
            codespaces.sort((x, y) -> Integer.compare(x.length(), y.length()));
        }
    }

    private void addBfRange(PdfObject fromObject, PdfObject toObject, PdfObject target) {
        if (!(fromObject instanceof PdfString from) || !(toObject instanceof PdfString to)
                || from.length() != to.length() || from.length() < 1 || from.length() > 4) {
            return;
        }
        long start = value(from.bytes());
        long end = value(to.bytes());
        if (end < start || end - start >= MAX_RANGE_ENTRIES) {
            return;
        }
        int length = from.length();
        if (target instanceof PdfArray array) {
            for (int i = 0; i <= end - start && i < array.size(); i++) {
                String text = destination(array.items().get(i));
                if (text != null) {
                    putUnicode(key(start + i, length), text);
                }
            }
        } else if (target instanceof PdfString base && base.length() > 0) {
            byte[] bytes = base.bytes().clone();
            for (long code = start; code <= end; code++) {
                putUnicode(key(code, length), utf16(bytes));
                // Increment the last byte, carrying into the previous one (common producer behaviour).
                int i = bytes.length - 1;
                while (i >= 0 && ++bytes[i] == 0) {
                    i--;
                }
            }
        }
    }

    private void putCid(long key, int cid) {
        if (entries++ < MAX_ENTRIES) {
            cids.put(key, cid);
        }
    }

    private void putUnicode(long key, String text) {
        if (entries++ < MAX_ENTRIES) {
            unicode.put(key, text);
        }
    }

    private static String destination(PdfObject object) {
        if (object instanceof PdfString string) {
            return utf16(string.bytes());
        }
        if (object instanceof PdfName name) {
            return GlyphList.unicode(name.value());
        }
        return null;
    }

    /** ToUnicode destinations are UTF-16BE; a lone byte is taken as Latin-1. */
    private static String utf16(byte[] bytes) {
        if (bytes.length == 1) {
            return String.valueOf((char) (bytes[0] & 0xFF));
        }
        int length = bytes.length - (bytes.length % 2);
        return new String(bytes, 0, length, StandardCharsets.UTF_16BE);
    }

    private static long key(byte[] code) {
        return key(value(code), code.length);
    }

    private static long key(long value, int length) {
        return ((long) length << 32) | (value & 0xFFFFFFFFL);
    }

    private static long value(byte[] bytes) {
        return value(bytes, 0, bytes.length);
    }

    private static long value(byte[] data, int offset, int length) {
        long value = 0;
        for (int i = 0; i < length && offset + i < data.length; i++) {
            value = (value << 8) | (data[offset + i] & 0xFF);
        }
        return value;
    }
}
