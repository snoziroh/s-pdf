package vn.fisca.pdf.reader;

/** The version in the file header: {@code %PDF-1.7} is (1, 7). */
public record PdfVersion(int major, int minor) implements Comparable<PdfVersion> {

    public PdfVersion {
        if (major < 0 || minor < 0) {
            throw new IllegalArgumentException("Negative version component");
        }
    }

    @Override
    public int compareTo(PdfVersion other) {
        return major != other.major ? Integer.compare(major, other.major) : Integer.compare(minor, other.minor);
    }

    @Override
    public String toString() {
        return major + "." + minor;
    }
}
