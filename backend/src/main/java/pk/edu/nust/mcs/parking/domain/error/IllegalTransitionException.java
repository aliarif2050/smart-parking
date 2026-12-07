package pk.edu.nust.mcs.parking.domain.error;

import java.util.Objects;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;

/**
 * Thrown when a parking session attempts an illegal lifecycle state transition.
 */
// SC:EXC-UNCHECKED - illegal state transition indicates a rule violation or caller bug
public class IllegalTransitionException extends ParkingException {

    private final SessionStatus from;
    private final SessionStatus to;

    /**
     * requires: from and to are non-null session statuses
     * effects:  constructs an exception describing the rejected transition from {@code from} to {@code to}
     */
    public IllegalTransitionException(SessionStatus from, SessionStatus to) {
        super("Cannot transition session from " + Objects.requireNonNull(from, "from must not be null")
                + " to " + Objects.requireNonNull(to, "to must not be null"));
        this.from = from;
        this.to = to;
    }

    /**
     * requires: message is non-blank
     * effects:  constructs an illegal transition exception with a custom message
     */
    public IllegalTransitionException(String message) {
        super(message);
        this.from = null;
        this.to = null;
    }

    /**
     * requires: none
     * effects:  returns the source status, or {@code null} if constructed with a message only
     */
    public SessionStatus from() {
        return from;
    }

    /**
     * requires: none
     * effects:  returns the target status, or {@code null} if constructed with a message only
     */
    public SessionStatus to() {
        return to;
    }
}
