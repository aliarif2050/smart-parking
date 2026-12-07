package pk.edu.nust.mcs.parking.domain.error;

/**
 * Base unchecked exception for domain and business-rule failures.
 */
// SC:INHERIT - root of the unchecked domain exception hierarchy
public abstract class ParkingException extends RuntimeException {

    protected ParkingException(String message) {
        super(message);
    }

    protected ParkingException(String message, Throwable cause) {
        super(message, cause);
    }
}
