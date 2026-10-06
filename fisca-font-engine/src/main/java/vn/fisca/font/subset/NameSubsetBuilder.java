package vn.fisca.font.subset;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Builds the subset 'name' table (format 0). Every record of the original is kept as is, in Unicode and legacy
 * encodings alike, except the PostScript name (ID 6), which becomes the subset name such as {@code ABCDEF+Arial}.
 * Without a Windows PostScript-name record one is added. Records with language-tag IDs (0x8000 and up, format 1
 * tables) and records pointing outside the table are dropped. If the strings would overflow the table's 16-bit
 * offsets, only the family, subfamily, full and PostScript names are kept.
 */
final class NameSubsetBuilder {

    private static final int POSTSCRIPT = 6;
    private static final Set<Integer> ESSENTIAL = Set.of(1, 2, 4, 6);

    private record Record(int platform, int encoding, int language, int nameId, byte[] value) {
    }

    private NameSubsetBuilder() {
    }

    /** @param original the font's 'name' table, or {@code null} when it has none */
    static byte[] build(FontDataReader original, String postScriptName) {
        List<Record> records = new ArrayList<>();
        boolean windowsPostScript = false;
        if (original != null && original.length() >= 6) {
            int count = original.u16At(2);
            int stringOffset = original.u16At(4);
            if ((long) count * 12 + 6 > original.length()) {
                throw new FontFormatException("'name' declares " + count + " records that do not fit");
            }
            for (int i = 0; i < count; i++) {
                long at = 6L + 12L * i;
                int platform = original.u16At(at);
                int encoding = original.u16At(at + 2);
                int language = original.u16At(at + 4);
                int nameId = original.u16At(at + 6);
                int length = original.u16At(at + 8);
                int offset = original.u16At(at + 10);
                if (language >= 0x8000 || (long) stringOffset + offset + length > original.length()) {
                    continue;
                }
                byte[] value;
                if (nameId == POSTSCRIPT) {
                    value = encode(platform, postScriptName);
                    windowsPostScript |= platform == 3;
                } else {
                    value = original.slice((long) stringOffset + offset, length).bytes(length);
                }
                records.add(new Record(platform, encoding, language, nameId, value));
            }
        }
        if (!windowsPostScript) {
            records.add(new Record(3, 1, 0x409, POSTSCRIPT, encode(3, postScriptName)));
        }
        records.sort(Comparator.comparingInt(Record::platform).thenComparingInt(Record::encoding)
                .thenComparingInt(Record::language).thenComparingInt(Record::nameId));

        byte[] table = assemble(records);
        if (table == null) {
            table = assemble(records.stream().filter(r -> ESSENTIAL.contains(r.nameId())).toList());
        }
        if (table == null) {
            throw new FontFormatException("'name' strings do not fit the table's 16-bit offsets");
        }
        return table;
    }

    private static byte[] encode(int platform, String text) {
        return text.getBytes(platform == 1 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16BE);
    }

    private static byte[] assemble(List<Record> records) {
        ByteArrayOutputStream strings = new ByteArrayOutputStream();
        int headerLength = 6 + 12 * records.size();
        ByteBuffer header = ByteBuffer.allocate(headerLength);
        header.putShort((short) 0).putShort((short) records.size()).putShort((short) headerLength);
        for (Record record : records) {
            if (record.value().length > 0xFFFF || strings.size() > 0xFFFF) {
                return null;
            }
            header.putShort((short) record.platform()).putShort((short) record.encoding())
                    .putShort((short) record.language()).putShort((short) record.nameId())
                    .putShort((short) record.value().length).putShort((short) strings.size());
            strings.writeBytes(record.value());
        }
        if (headerLength > 0xFFFF) {
            return null;
        }
        ByteBuffer out = ByteBuffer.allocate(headerLength + strings.size());
        out.put(header.array()).put(strings.toByteArray());
        return out.array();
    }
}
