package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that rendering was stopped because it exceeded the configured
 * {@link vn.fisca.pdfmaker.api.RenderOptions#timeout() timeout}. No partial
 * output is returned.
 */
public class RenderTimeoutException extends RenderException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a render-timeout exception.
     *
     * @param message description of the timeout
     */
    public RenderTimeoutException(String message) {
        super(message);
    }
}
