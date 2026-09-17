package vn.fisca.pdfmaker.font;

import java.util.List;

/**
 * Provides explicitly configured fallback font families.
 *
 * <p>A fallback resolver must never inspect arbitrary system fonts and
 * silently select one.</p>
 */
public interface FontFallbackResolver {

    /**
     * Returns fallback families for a request in deterministic priority
     * order.
     *
     * @param request original font request
     * @return ordered fallback families
     */
    List<FontFamily> fallbackFamilies(
            FontRequest request
    );
}