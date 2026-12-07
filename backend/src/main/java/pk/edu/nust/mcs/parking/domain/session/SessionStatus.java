package pk.edu.nust.mcs.parking.domain.session;

/**
 * Lifecycle states of a parking session and allowed transitions.
 */
// SC:ENUM - state transition rules are encapsulated directly with the enum constants
public enum SessionStatus {
    ACTIVE,
    AWAITING_PAYMENT,
    CLOSED,
    CANCELLED;

    /**
     * requires: none
     * effects:  returns true iff transitioning from {@code this} to {@code next} is valid;
     *           terminal states {@code CLOSED} and {@code CANCELLED} always return false
     */
    // SC:SPEC - state machine transition contract
    public boolean canMoveTo(SessionStatus next) {
        if (next == null) {
            return false;
        }
        return switch (this) {
            case ACTIVE -> next == AWAITING_PAYMENT || next == CANCELLED;
            case AWAITING_PAYMENT -> next == CLOSED;
            case CLOSED, CANCELLED -> false;
        };
    }
}
