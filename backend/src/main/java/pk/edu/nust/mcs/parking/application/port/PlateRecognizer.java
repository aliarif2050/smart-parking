package pk.edu.nust.mcs.parking.application.port;

import java.util.List;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;

/**
 * Output port for extracting raw license plate text candidates from gate captures.
 */
public interface PlateRecognizer {

    /**
     * requires: frame is non-null
     * effects:  returns one or more raw OCR reads from {@code frame};
     *           throws {@link PlateRecognitionException} if the recognizer times out or is unavailable
     */
    // SC:EXC-CHECKED - checked exception forces callers to provide manual fallback
    List<RecognizedRead> recognize(CapturedFrame frame) throws PlateRecognitionException;
}
