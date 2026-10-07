package vn.fisca.pdf.backend;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/**
 * Finds the {@link PdfBackend} for a {@link PdfBackendType} through {@link PdfBackendProvider} services. Lookup is
 * explicit by type and never depends on provider order: two providers for one type are an error, and a missing or
 * unloadable provider is reported as {@link PdfBackendUnavailableException}, not as a classloading error.
 */
public final class PdfBackends {

    private PdfBackends() {
    }

    public static PdfBackend create(PdfBackendType type) {
        Objects.requireNonNull(type, "type");
        List<PdfBackendProvider> providers = providers(type, ServiceLoader.load(PdfBackendProvider.class));
        if (providers.isEmpty()) {
            providers = providers(type, ServiceLoader.load(PdfBackendProvider.class, PdfBackends.class.getClassLoader()));
        }
        if (providers.isEmpty()) {
            throw unavailable(type, null);
        }
        if (providers.size() > 1) {
            throw new IllegalStateException("Several PDF backend providers claim " + type + ": " + providers.stream()
                    .map(provider -> provider.getClass().getName()).sorted().toList());
        }
        try {
            return providers.get(0).create();
        } catch (LinkageError missingLibrary) {
            throw unavailable(type, missingLibrary);
        }
    }

    private static List<PdfBackendProvider> providers(PdfBackendType type, ServiceLoader<PdfBackendProvider> loader) {
        List<PdfBackendProvider> matching = new ArrayList<>();
        var iterator = loader.iterator();
        while (true) {
            try {
                if (!iterator.hasNext()) {
                    return matching;
                }
                PdfBackendProvider provider = iterator.next();
                if (provider.type() == type) {
                    matching.add(provider);
                }
            } catch (ServiceConfigurationError | LinkageError unusableProvider) {
                // A provider whose own classes cannot load serves nothing; other providers stay usable.
            }
        }
    }

    private static PdfBackendUnavailableException unavailable(PdfBackendType type, Throwable cause) {
        String message = switch (type) {
            case PDFBOX -> "PDFBox backend is not available on the runtime classpath; add fisca-pdf-backend-pdfbox "
                    + "and Apache PDFBox, or select " + PdfBackendType.FISCA;
            case FISCA -> "Fisca backend is not available on the runtime classpath; add fisca-pdf-writer";
        };
        return new PdfBackendUnavailableException(type, message, cause);
    }
}
