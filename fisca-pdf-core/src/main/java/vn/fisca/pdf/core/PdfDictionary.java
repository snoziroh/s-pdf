package vn.fisca.pdf.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** An immutable PDF dictionary; entries keep insertion order so serialization is deterministic. */
public final class PdfDictionary implements PdfObject {

    private static final PdfDictionary EMPTY = new PdfDictionary(Map.of());

    private final Map<PdfName, PdfObject> entries;

    private PdfDictionary(Map<PdfName, PdfObject> entries) {
        this.entries = entries;
    }

    public static PdfDictionary empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Map<PdfName, PdfObject> entries() {
        return entries;
    }

    public PdfObject get(String key) {
        return entries.get(PdfName.of(key));
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** A copy of this dictionary with {@code key} set (replacing an existing entry in place). */
    public PdfDictionary with(String key, PdfObject value) {
        return toBuilder().put(key, value).build();
    }

    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.entries.putAll(entries);
        return builder;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PdfDictionary dictionary && entries.equals(dictionary.entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }

    @Override
    public String toString() {
        return "PdfDictionary" + entries;
    }

    public static final class Builder {

        private final Map<PdfName, PdfObject> entries = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder put(PdfName key, PdfObject value) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            entries.put(key, value);
            return this;
        }

        public Builder put(String key, PdfObject value) {
            return put(PdfName.of(key), value);
        }

        /** Sets a name-valued entry, e.g. {@code putName("Type", "Catalog")}. */
        public Builder putName(String key, String name) {
            return put(key, PdfName.of(name));
        }

        public Builder remove(String key) {
            entries.remove(PdfName.of(key));
            return this;
        }

        public Builder putInt(String key, long number) {
            return put(key, PdfNumber.of(number));
        }

        public PdfDictionary build() {
            return entries.isEmpty()
                    ? EMPTY
                    : new PdfDictionary(Collections.unmodifiableMap(new LinkedHashMap<>(entries)));
        }
    }
}
