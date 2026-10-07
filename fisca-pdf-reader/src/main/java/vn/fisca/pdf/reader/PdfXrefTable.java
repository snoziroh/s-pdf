package vn.fisca.pdf.reader;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The merged cross-reference of a document: for each object number, the entry of the newest revision that mentions
 * it. A FREE entry in a newer revision hides the object from older ones.
 */
public final class PdfXrefTable {

    private final Map<Integer, PdfXrefEntry> entries = new HashMap<>();

    /** Adds {@code entry} unless a newer revision already decided this object number. */
    void addIfAbsent(PdfXrefEntry entry) {
        entries.putIfAbsent(entry.objectNumber(), entry);
    }

    public PdfXrefEntry get(int objectNumber) {
        return entries.get(objectNumber);
    }

    public int size() {
        return entries.size();
    }

    public Map<Integer, PdfXrefEntry> entries() {
        return Collections.unmodifiableMap(entries);
    }
}
