package pk.edu.nust.mcs.parking.domain.error;

/**
 * Thrown when creating a resource violates uniqueness or active-state rules.
 */
// SC:EXC-UNCHECKED - represents a domain conflict mapped to HTTP 409
public class DuplicateResourceException extends ParkingException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
