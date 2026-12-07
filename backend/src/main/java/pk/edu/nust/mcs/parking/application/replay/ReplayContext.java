package pk.edu.nust.mcs.parking.application.replay;

import java.util.List;
import java.util.Objects;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;

/**
 * Thread-scoped context active only on a {@link ReplayEngine} worker thread while invoking gate
 * and slot services, allowing real application services to observe the current replay run ID and
 * clip OCR reads without altering live request paths.
 */
public final class ReplayContext {

    private static final ThreadLocal<ReplayContext> CURRENT = new ThreadLocal<>();

    private final long runId;
    private final long jobId;
    private final String jobKey;
    private final long clipId;
    private final PlateRecognizer delegateRecognizer;

    private ReplayContext(
            long runId,
            long jobId,
            String jobKey,
            long clipId,
            PlateRecognizer delegateRecognizer) {
        this.runId = runId;
        this.jobId = jobId;
        this.jobKey = Objects.requireNonNull(jobKey, "jobKey must not be null");
        this.clipId = clipId;
        this.delegateRecognizer = Objects.requireNonNull(delegateRecognizer, "delegateRecognizer must not be null");
    }

    public static ReplayContext current() {
        return CURRENT.get();
    }

    public static Scope open(
            long runId,
            long jobId,
            String jobKey,
            long clipId,
            PlateRecognizer delegateRecognizer) {
        ReplayContext previous = CURRENT.get();
        CURRENT.set(new ReplayContext(runId, jobId, jobKey, clipId, delegateRecognizer));
        return () -> {
            if (previous != null) {
                CURRENT.set(previous);
            } else {
                CURRENT.remove();
            }
        };
    }

    public long runId() {
        return runId;
    }

    public long jobId() {
        return jobId;
    }

    public String jobKey() {
        return jobKey;
    }

    public long clipId() {
        return clipId;
    }

    public List<RecognizedRead> recognize(CapturedFrame frame) throws PlateRecognitionException {
        return delegateRecognizer.recognize(frame);
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
