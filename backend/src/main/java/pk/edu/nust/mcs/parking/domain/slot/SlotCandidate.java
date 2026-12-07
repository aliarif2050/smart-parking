package pk.edu.nust.mcs.parking.domain.slot;

import java.time.Duration;
import java.time.Instant;

/**
 * Immutable candidate snapshot used by {@link SlotAllocator} to select the best slot.
 *
 * <p>AF(...) = a parking slot with {@code slotId}, label, gate {@code distanceRank}, {@code status},
 * and optional {@code nextBookingStart}.
 * RI: slotId &gt; 0, label non-blank, distanceRank &gt;= 0, status != null.
 */
// SC:IMMUTABLE - record value object passed into slot allocation strategies
public record SlotCandidate(
        long slotId,
        String label,
        int distanceRank,
        SlotStatus status,
        Instant nextBookingStart) {

    /**
     * requires: slotId &gt; 0, label non-blank, distanceRank &gt;= 0, status non-null
     * effects:  constructs a slot allocation candidate
     */
    public SlotCandidate {
        // SC:PRECOND - validate candidate invariants at construction boundary
        if (slotId <= 0) {
            throw new IllegalArgumentException("slotId must be positive");
        }
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("label must not be blank");
        }
        if (distanceRank < 0) {
            throw new IllegalArgumentException("distanceRank must not be negative");
        }
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
    }

    /**
     * requires: slotId &gt; 0, label non-blank, distanceRank &gt;= 0, status non-null
     * effects:  constructs a slot candidate with no upcoming booking
     */
    // SC:OVERLOAD - convenience constructor for slots without an upcoming booking
    public SlotCandidate(long slotId, String label, int distanceRank, SlotStatus status) {
        this(slotId, label, distanceRank, status, null);
    }

    /**
     * requires: now and buffer are non-null and buffer is not negative
     * effects:  returns true iff the slot is {@link SlotStatus#FREE} and has no upcoming booking
     *           starting at or before {@code now.plus(buffer)}
     */
    // SC:SPEC - eligibility rule combining slot status and 2-hour booking guard window
    public boolean isEligibleAt(Instant now, Duration buffer) {
        if (now == null || buffer == null || buffer.isNegative()) {
            throw new IllegalArgumentException("now and non-negative buffer are required");
        }
        if (!status.canAllocate()) {
            return false;
        }
        if (nextBookingStart == null) {
            return true;
        }
        return nextBookingStart.isAfter(now.plus(buffer));
    }
}
