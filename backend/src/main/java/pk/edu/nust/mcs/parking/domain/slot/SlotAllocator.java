package pk.edu.nust.mcs.parking.domain.slot;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Strategy interface for choosing one eligible parking slot for an arriving vehicle.
 */
public interface SlotAllocator {

    /**
     * requires: candidates is non-null and contains non-null {@link SlotCandidate} elements
     * effects:  returns the chosen eligible slot, or {@link Optional#empty()} if no slot is eligible
     */
    // SC:OPTIONAL - absence of an eligible slot is returned explicitly rather than null
    Optional<SlotCandidate> select(List<SlotCandidate> candidates);

    /**
     * requires: clock and bookingBuffer are non-null and bookingBuffer is not negative
     * effects:  returns the default nearest-rank slot allocator strategy
     */
    // SC:CAST-UP - upcasts NearestSlotAllocator to SlotAllocator strategy interface
    static SlotAllocator nearest(Clock clock, Duration bookingBuffer) {
        return new NearestSlotAllocator(clock, bookingBuffer);
    }
}
