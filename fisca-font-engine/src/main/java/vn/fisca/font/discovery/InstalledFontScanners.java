package vn.fisca.font.discovery;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/**
 * The scanners available on the classpath: the built-in TrueType and TrueType-collection scanners first, then registered
 * providers in class name order, so a given file is always handled by the same scanner. A provider that cannot load (for example
 * because its libraries were left out) is skipped; the files it would have handled are then not indexed.
 */
public final class InstalledFontScanners {

    private static final List<InstalledFontScanner> BUILT_IN =
            List.of(new TrueTypeInstalledFontScanner(), new TrueTypeCollectionScanner());

    private InstalledFontScanners() {
    }

    /** The faces of {@code file}; empty when no scanner accepts it. */
    public static List<InstalledFontFace> scan(Path file) throws IOException {
        for (InstalledFontScanner scanner : scanners()) {
            if (scanner.accepts(file)) {
                return scanner.scan(file);
            }
        }
        return List.of();
    }

    /** Whether a collection member covers {@code probe}; false when no scanner can read it. */
    public static boolean collectionCovers(byte[] collection, String member, String probe) throws IOException {
        for (InstalledFontScanner scanner : scanners()) {
            if (scanner.collectionCovers(collection, member, probe)) {
                return true;
            }
        }
        return false;
    }

    private static List<InstalledFontScanner> scanners() {
        List<InstalledFontScanner> providers = new ArrayList<>();
        var iterator = ServiceLoader.load(InstalledFontScanner.class).iterator();
        while (true) {
            try {
                if (!iterator.hasNext()) {
                    break;
                }
                providers.add(iterator.next());
            } catch (ServiceConfigurationError | LinkageError unusable) {
                // Skipped: see the class comment.
            }
        }
        providers.sort(Comparator.comparing(provider -> provider.getClass().getName()));
        List<InstalledFontScanner> all = new ArrayList<>();
        all.addAll(BUILT_IN);
        all.addAll(providers);
        return all;
    }
}
