package pk.edu.nust.mcs.parking.domain.error;

/**
 * Thrown when a slot allocation, booking window, or relocation conflicts with slot state.
 */
// SC:EXC-UNCHECKED - slot state or booking window conflict mapped to HTTP 409
public class SlotConflictException extends ParkingException {

    /**
     * requires: message is non-null
     * effects:  constructs a slot conflict exception with {@code message}
     */
    public SlotConflictException(String message) {
        super(message);
    }

    /**
     * requires: message is non-null
     * effects:  constructs a slot conflict exception with {@code message} and {@code cause}
     */
    public SlotConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}
