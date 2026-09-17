package vn.fisca.pdfmaker.importer.spi;

import vn.fisca.pdfmaker.api.DocumentFormat;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable registry of document importers indexed by concrete document
 * format.
 *
 * <p>Exactly one importer may be registered for a given format. Ambiguous
 * registrations are rejected during construction rather than resolved by
 * ordering or priority.</p>
 *
 * <p>The registry performs lookup only. It does not detect input formats and
 * does not decide how unsupported formats are exposed through the public
 * rendering API.</p>
 */
public final class ImporterRegistry {

    private final List<DocumentImporter> importers;
    private final Map<DocumentFormat, DocumentImporter>
            importerByFormat;
    private final Set<DocumentFormat> registeredFormats;

    /**
     * Creates an importer registry.
     *
     * @param importers importer implementations to register
     * @throws NullPointerException when the importer list, an importer or its
     *                              supported-format set is {@code null}
     * @throws IllegalArgumentException when an importer supports no formats,
     *                                  declares AUTO/UNKNOWN, or two importers
     *                                  declare the same format
     */
    public ImporterRegistry(
            List<? extends DocumentImporter> importers
    ) {
        Objects.requireNonNull(
                importers,
                "importers must not be null"
        );

        this.importers = copyAndValidateImporters(
                importers
        );

        EnumMap<DocumentFormat, DocumentImporter>
                registrations =
                new EnumMap<>(DocumentFormat.class);

        for (DocumentImporter importer : this.importers) {
            registerImporter(
                    registrations,
                    importer
            );
        }

        this.importerByFormat =
                Map.copyOf(registrations);

        this.registeredFormats =
                Set.copyOf(registrations.keySet());
    }

    /**
     * Finds the importer registered for a concrete format.
     *
     * @param format document format
     * @return registered importer, or an empty optional
     */
    public Optional<DocumentImporter> findImporter(
            DocumentFormat format
    ) {
        Objects.requireNonNull(
                format,
                "format must not be null"
        );

        return Optional.ofNullable(
                importerByFormat.get(format)
        );
    }

    /**
     * Determines whether an importer is registered for a format.
     *
     * @param format document format
     * @return {@code true} when an importer is registered
     */
    public boolean supports(DocumentFormat format) {
        Objects.requireNonNull(
                format,
                "format must not be null"
        );

        return importerByFormat.containsKey(format);
    }

    /**
     * Returns all registered concrete document formats.
     *
     * @return immutable set of registered formats
     */
    public Set<DocumentFormat> registeredFormats() {
        return registeredFormats;
    }

    /**
     * Returns the registered importer instances.
     *
     * @return immutable importer list
     */
    public List<DocumentImporter> importers() {
        return importers;
    }

    private static List<DocumentImporter>
    copyAndValidateImporters(
            List<? extends DocumentImporter> source
    ) {
        for (DocumentImporter importer : source) {
            Objects.requireNonNull(
                    importer,
                    "importers must not contain null"
            );
        }

        return List.copyOf(source);
    }

    private static void registerImporter(
            EnumMap<DocumentFormat, DocumentImporter>
                    registrations,
            DocumentImporter importer
    ) {
        Set<DocumentFormat> supportedFormats =
                Objects.requireNonNull(
                        importer.supportedFormats(),
                        "supportedFormats must not be null"
                );

        if (supportedFormats.isEmpty()) {
            throw new IllegalArgumentException(
                    "Importer must support at least one format: "
                            + importer.getClass().getName()
            );
        }

        for (DocumentFormat format : supportedFormats) {
            Objects.requireNonNull(
                    format,
                    "supportedFormats must not contain null"
            );

            validateConcreteFormat(
                    importer,
                    format
            );

            DocumentImporter existing =
                    registrations.putIfAbsent(
                            format,
                            importer
                    );

            if (existing != null) {
                throw new IllegalArgumentException(
                        "Multiple importers registered for format "
                                + format
                                + ": "
                                + existing.getClass().getName()
                                + " and "
                                + importer.getClass().getName()
                );
            }
        }
    }

    private static void validateConcreteFormat(
            DocumentImporter importer,
            DocumentFormat format
    ) {
        if (format == DocumentFormat.AUTO
                || format == DocumentFormat.UNKNOWN) {

            throw new IllegalArgumentException(
                    "Importer "
                            + importer.getClass().getName()
                            + " declares non-concrete format "
                            + format
            );
        }
    }
}