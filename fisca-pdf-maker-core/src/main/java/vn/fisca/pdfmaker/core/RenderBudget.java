package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;

import java.io.ByteArrayOutputStream;
import java.time.Duration;

/**
 * Time, page and output limits of the render running on the current thread.
 *
 * <p>Rendering is synchronous, so the budget is bound to the calling thread
 * instead of being passed through every layouter. Layout loops call
 * {@link #checkpoint()}; page creation calls {@link #pageAdded(int)}. Both
 * are no-ops outside {@link #run}. A checkpoint also stops a render whose
 * thread was interrupted, so callers can cancel it with
 * {@code Future.cancel(true)}.</p>
 *
 * <p>Violations are thrown as the unchecked {@link Exceeded}, which passes
 * through the renderers' generic exception handling and is translated to the
 * public exception by {@link DefaultDocumentRenderer}.</p>
 */
final class RenderBudget {

    private static final ThreadLocal<RenderBudget> CURRENT = new ThreadLocal<>();

    private final Duration timeout;
    private final long deadline;
    private final int maxPages;
    private final long maxOutputBytes;

    private RenderBudget(Duration timeout, int maxPages, long maxOutputBytes) {
        this.timeout = timeout;
        this.deadline = timeout == null ? 0 : System.nanoTime() + timeout.toNanos();
        this.maxPages = maxPages;
        this.maxOutputBytes = maxOutputBytes;
    }

    static RenderBudget of(RenderOptions options) {
        return new RenderBudget(
                options.timeout().orElse(null),
                options.maxPages().orElse(Integer.MAX_VALUE),
                options.maxOutputBytes().orElse(Long.MAX_VALUE)
        );
    }

    /** Runs {@code work} with this budget bound to the current thread. */
    <T, E extends Exception> T run(Work<T, E> work) throws E {
        RenderBudget previous = CURRENT.get();
        CURRENT.set(this);

        try {
            checkpoint();
            return work.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /** Stops the render when its time is up or its thread was interrupted. */
    static void checkpoint() {
        RenderBudget budget = CURRENT.get();

        if (budget == null) {
            return;
        }

        if (Thread.currentThread().isInterrupted()) {
            throw new Exceeded(Kind.INTERRUPTED, "Rendering was interrupted");
        }

        if (budget.timeout != null && System.nanoTime() - budget.deadline >= 0) {
            throw new Exceeded(Kind.TIMEOUT, "Rendering exceeded the timeout of " + budget.timeout);
        }
    }

    /** Called right after a page is added; {@code pageCount} includes it. */
    static void pageAdded(int pageCount) {
        RenderBudget budget = CURRENT.get();

        if (budget == null) {
            return;
        }

        if (pageCount > budget.maxPages) {
            throw new Exceeded(
                    RenderLimitExceededException.Limit.PAGES,
                    "Rendering produced more than " + budget.maxPages + " pages"
            );
        }

        checkpoint();
    }

    /** Buffer for the finished PDF that fails as soon as it outgrows the output limit. */
    static ByteArrayOutputStream outputBuffer() {
        RenderBudget budget = CURRENT.get();
        long limit = budget == null ? Long.MAX_VALUE : budget.maxOutputBytes;

        return new ByteArrayOutputStream() {
            @Override
            public synchronized void write(int b) {
                ensureRoom(1);
                super.write(b);
            }

            @Override
            public synchronized void write(byte[] bytes, int offset, int length) {
                ensureRoom(length);
                super.write(bytes, offset, length);
            }

            private void ensureRoom(int length) {
                if ((long) count + length > limit) {
                    throw new Exceeded(
                            RenderLimitExceededException.Limit.OUTPUT_BYTES,
                            "Rendered PDF exceeds " + limit + " bytes"
                    );
                }
            }
        };
    }

    /** Finds a budget violation anywhere in a failure's cause chain. */
    static Exceeded find(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof Exceeded exceeded) {
                return exceeded;
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }

    @FunctionalInterface
    interface Work<T, E extends Exception> {
        T run() throws E;
    }

    enum Kind {
        TIMEOUT,
        INTERRUPTED,
        LIMIT
    }

    /** A budget violation travelling through renderer exception handling. */
    static final class Exceeded extends RuntimeException {

        private final Kind kind;
        private final RenderLimitExceededException.Limit limit;

        Exceeded(Kind kind, String message) {
            super(message, null, false, false);
            this.kind = kind;
            this.limit = null;
        }

        Exceeded(RenderLimitExceededException.Limit limit, String message) {
            super(message, null, false, false);
            this.kind = Kind.LIMIT;
            this.limit = limit;
        }

        Kind kind() {
            return kind;
        }

        RenderLimitExceededException.Limit limit() {
            return limit;
        }
    }
}
