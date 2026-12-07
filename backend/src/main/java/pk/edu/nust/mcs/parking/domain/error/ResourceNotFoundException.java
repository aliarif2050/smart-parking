package pk.edu.nust.mcs.parking.domain.error;

/**
 * Thrown when a requested domain entity cannot be found.
 */
// SC:EXC-UNCHECKED - represents a missing resource mapped to HTTP 404
public class ResourceNotFoundException extends ParkingException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
