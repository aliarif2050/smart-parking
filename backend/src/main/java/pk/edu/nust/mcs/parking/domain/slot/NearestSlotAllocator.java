package pk.edu.nust.mcs.parking.domain.slot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Allocates the eligible {@link SlotStatus#FREE} slot with the lowest {@code distanceRank},
 * excluding any slot that has a confirmed booking starting within the configured buffer (default 2h).
 */
public final class NearestSlotAllocator implements SlotAllocator {

    public static final Duration DEFAULT_BOOKING_BUFFER = Duration.ofHours(2);

    private final Clock clock;
    private final Duration bookingBuffer;

    /**
     * requires: none
     * effects:  constructs a nearest-slot allocator using UTC system clock and 2-hour booking buffer
     */
    public NearestSlotAllocator() {
        this(Clock.systemUTC(), DEFAULT_BOOKING_BUFFER);
    }

    /**
     * requires: clock and bookingBuffer are non-null and bookingBuffer is not negative
     * effects:  constructs a nearest-slot allocator using {@code clock} and {@code bookingBuffer}
     */
    public NearestSlotAllocator(Clock clock, Duration bookingBuffer) {
        // SC:PRECOND - guard clock and duration invariants
        if (clock == null || bookingBuffer == null || bookingBuffer.isNegative()) {
            throw new IllegalArgumentException("clock and non-negative bookingBuffer are required");
        }
        this.clock = clock;
        this.bookingBuffer = bookingBuffer;
    }

    /**
     * requires: candidates is non-null and contains no null elements
     * effects:  returns the eligible free slot with lowest {@code distanceRank}
     *           (breaking ties by lowest {@code slotId}), or empty if none are eligible
     */
    // SC:POLY - concrete strategy override invoked via SlotAllocator
    @Override
    public Optional<SlotCandidate> select(List<SlotCandidate> candidates) {
        if (candidates == null) {
            throw new IllegalArgumentException("candidates must not be null");
        }
        Instant now = clock.instant();
        // SC:STREAMS - filter eligible candidates and pick minimum distanceRank
        return candidates.stream()
                .map(c -> {
                    if (c == null) {
                        throw new IllegalArgumentException("candidate must not be null");
                    }
                    return c;
                })
                .filter(c -> c.isEligibleAt(now, bookingBuffer))
                // SC:COMPARE - deterministic tie-breaking by distanceRank then slotId
                .min(Comparator.comparingInt(SlotCandidate::distanceRank)
                        .thenComparingLong(SlotCandidate::slotId));
    }
}
