package pk.edu.nust.mcs.parking.domain.error;

/**
 * Thrown when no eligible free slot is available in the requested parking lot.
 */
// SC:EXC-UNCHECKED - lot capacity exhaustion maps to HTTP 409 conflict
public class LotFullException extends ParkingException {

    private final Long lotId;

    /**
     * requires: none
     * effects:  constructs a lot-full exception referencing {@code lotId}
     */
    public LotFullException(Long lotId) {
        super("Parking lot " + (lotId == null ? "unknown" : lotId) + " is full");
        this.lotId = lotId;
    }

    /**
     * requires: message is non-null
     * effects:  constructs a lot-full exception with a custom message
     */
    public LotFullException(String message) {
        super(message);
        this.lotId = null;
    }

    /**
     * requires: none
     * effects:  returns the lot identifier if provided, otherwise {@code null}
     */
    public Long lotId() {
        return lotId;
    }
}
