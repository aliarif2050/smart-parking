package pk.edu.nust.mcs.parking.infrastructure.inference;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.application.replay.ReplayContext;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;

/**
 * Offline simulated {@link PlateRecognizer} used in development, automated tests, and the safe demo mode.
 * Supports explicit plate/confidence overrides as well as a deterministic timeout simulation hook.
 */
@Component
@ConditionalOnProperty(name = "parking.vision.mode", havingValue = "simulated", matchIfMissing = true)
public class SimulatedPlateRecognizer implements PlateRecognizer {

    private static final List<RecognizedRead> DEMO_SCRIPT = List.of(
            new RecognizedRead("ABC-123", 0.95, null, 0L),
            new RecognizedRead("LEA-4512", 0.93, null, 0L),
            new RecognizedRead("ICT-804", 0.91, null, 0L),
            new RecognizedRead("A8?-12", 0.72, null, 0L)
    );

    private final AtomicInteger scriptCursor = new AtomicInteger(0);
    private volatile boolean simulateTimeout;

    public void setSimulateTimeout(boolean simulateTimeout) {
        this.simulateTimeout = simulateTimeout;
    }

    public boolean isSimulateTimeout() {
        return simulateTimeout;
    }

    public void resetScript() {
        scriptCursor.set(0);
    }

    // SC:POLY - simulated strategy selected via Spring configuration without changing EntryService/ExitService
    @Override
    public List<RecognizedRead> recognize(CapturedFrame frame) throws PlateRecognitionException {
        if (frame == null) {
            throw new IllegalArgumentException("frame must not be null");
        }
        ReplayContext replayContext = ReplayContext.current();
        if (replayContext != null) {
            return replayContext.recognize(frame);
        }
        if (simulateTimeout || "__TIMEOUT__".equals(frame.simulatedPlate())) {
            throw new PlateRecognitionException("Simulated plate recognizer timed out");
        }
        String overridePlate = frame.simulatedPlate();
        Double overrideConf = frame.simulatedConfidence();
        if (overridePlate != null && !overridePlate.isBlank()) {
            double confidence = overrideConf != null ? overrideConf : 0.95;
            return List.of(new RecognizedRead(overridePlate.trim(), confidence, null, 0L));
        }
        if (overrideConf != null) {
            String fallbackRaw = overrideConf < 0.80 ? "A8?-12" : "ABC-123";
            return List.of(new RecognizedRead(fallbackRaw, overrideConf, null, 0L));
        }
        int idx = Math.floorMod(scriptCursor.getAndIncrement(), DEMO_SCRIPT.size());
        return List.of(DEMO_SCRIPT.get(idx));
    }
}
