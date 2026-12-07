package pk.edu.nust.mcs.parking.domain.error;

/**
 * Checked exception raised when an external or simulated plate recognizer fails or times out.
 * Callers must handle this failure explicitly by falling back to manual entry or QR ticket issuance.
 */
// SC:EXC-CHECKED - checked exception forces callers to handle recognizer outage explicitly
public class PlateRecognitionException extends Exception {

    /**
     * requires: message is non-null
     * effects:  constructs a checked plate recognition failure with {@code message}
     */
    public PlateRecognitionException(String message) {
        super(message);
    }

    /**
     * requires: message is non-null
     * effects:  constructs a checked plate recognition failure with {@code message} and {@code cause}
     */
    public PlateRecognitionException(String message, Throwable cause) {
        super(message, cause);
    }
}
