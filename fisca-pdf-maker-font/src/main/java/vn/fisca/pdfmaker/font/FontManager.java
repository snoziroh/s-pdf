package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.api.exception.FontException;
import vn.fisca.pdfmaker.api.exception.FontNotFoundException;

import java.util.Objects;

/**
 * High-level deterministic font service consumed by text and layout.
 */
public interface FontManager {

    /**
     * Resolves a font request according to configured policy.
     *
     * @param request font request
     * @return resolved font
     * @throws FontException when resolution fails
     */
    ResolvedFont resolve(
            FontRequest request
    ) throws FontException;

    /**
     * Resolves a font that covers the complete text range.
     *
     * <p>The default implementation preserves compatibility with existing
     * managers. Coverage-aware managers should override this method so they
     * can continue searching configured fallbacks.</p>
     *
     * @param request font request
     * @param text text requiring font coverage
     * @return resolved font
     * @throws FontException when no permitted face covers the text
     */
    default ResolvedFont resolve(
            FontRequest request,
            String text
    ) throws FontException {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        ResolvedFont resolvedFont =
                resolve(request);

        if (!resolvedFont.face()
                .coverage()
                .supportsAll(text)) {
            throw new FontNotFoundException(
                    "Resolved font "
                            + resolvedFont.face()
                            .postScriptName()
                            + " does not cover the requested text"
            );
        }

        return resolvedFont;
    }

    /**
     * Returns configured font-resolution mode.
     *
     * @return resolution mode
     */
    FontResolutionMode resolutionMode();
}