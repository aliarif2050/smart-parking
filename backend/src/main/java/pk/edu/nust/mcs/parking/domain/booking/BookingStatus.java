package pk.edu.nust.mcs.parking.domain.booking;

/**
 * Lifecycle states of an advance slot reservation.
 */
// SC:ENUM - booking lifecycle state machine transitions
public enum BookingStatus {
    CONFIRMED,
    CHECKED_IN,
    COMPLETED,
    CANCELLED,
    EXPIRED;

    /**
     * requires: none
     * effects:  returns true iff transitioning from {@code this} to {@code next} is permitted
     */
    // SC:SPEC - explicit transition rule contract for reservations
    public boolean canMoveTo(BookingStatus next) {
        if (next == null) {
            return false;
        }
        return switch (this) {
            case CONFIRMED -> next == CHECKED_IN || next == CANCELLED || next == EXPIRED;
            case CHECKED_IN -> next == COMPLETED;
            case COMPLETED, CANCELLED, EXPIRED -> false;
        };
    }
}
