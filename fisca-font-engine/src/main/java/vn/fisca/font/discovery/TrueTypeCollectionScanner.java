package vn.fisca.font.discovery;

import vn.fisca.font.FontFormatException;
import vn.fisca.font.TrueTypeCollection;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Indexes the members of TrueType collections ({@code .ttc}) with the same name/OS/2/head reading as standalone
 * fonts. Only the header and each member's metadata are read, never outlines, and the file is not read whole.
 * The faces are discoverable but not renderable (see {@link InstalledFontFace#renderable()}).
 */
public final class TrueTypeCollectionScanner implements InstalledFontScanner {

    @Override
    public boolean accepts(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ttc");
    }

    /**
     * @throws FontFormatException when the collection header is malformed; a member that is damaged, truncated or has
     *         CFF2 outlines is skipped and the others are still indexed
     */
    @Override
    public List<InstalledFontFace> scan(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = channel.size();
            ByteBuffer prefix = ByteBuffer.allocate((int) Math.min(size, TrueTypeCollection.MAX_HEADER_BYTES));
            while (prefix.hasRemaining()) {
                if (channel.read(prefix, prefix.position()) < 0) {
                    throw new FontFormatException("Unexpected end of collection file");
                }
            }
            TrueTypeCollection.Header header = TrueTypeCollection.Header.parse(prefix.array(), size);
            List<InstalledFontFace> faces = new ArrayList<>();
            for (int member = 0; member < header.memberCount(); member++) {
                try {
                    faces.addAll(TrueTypeInstalledFontScanner.identify(channel, header.memberOffset(member), size, member));
                } catch (FontFormatException | IOException damagedMember) {
                    // Skipped: one bad member must not hide the others.
                }
            }
            return faces;
        }
    }

    @Override
    public boolean collectionCovers(byte[] collection, String member, String probe) {
        try {
            TrueTypeCollection parsed = TrueTypeCollection.parse(collection);
            int index = member.startsWith("#") ? parseIndex(member) : parsed.indexOf(member);
            return index >= 0 && index < parsed.header().memberCount() && parsed.supportsText(index, probe);
        } catch (FontFormatException unreadable) {
            return false;
        }
    }

    private static int parseIndex(String member) {
        try {
            return Integer.parseInt(member.substring(1));
        } catch (NumberFormatException notAnIndex) {
            return -1;
        }
    }
}
