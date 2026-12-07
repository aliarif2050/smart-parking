package pk.edu.nust.mcs.parking.domain.occupancy;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Filters transient overhead camera flicker by requiring {@code threshold} (default 3)
 * identical consecutive observations before confirming an occupancy state transition.
 *
 * <p>AF(trackers, initialConfirmed, threshold) = per-slot debounced occupancy state and pending streak.
 * RI: {@code threshold >= 1} and for every slot tracker {@code 0 <= pendingStreak < threshold}.
 * Safety from rep exposure: internal tracker map and mutable nodes are private and never returned.
 */
// SC:AF-RI - documents debouncer AF, RI, and encapsulation of mutable per-slot trackers
public final class OccupancyDebouncer {

    public static final int DEFAULT_THRESHOLD = 3;
    private static final long DEFAULT_SLOT_ID = 0L;

    private static final class SlotTracker {
        private boolean confirmed;
        private int pendingStreak;

        private SlotTracker(boolean confirmed) {
            this.confirmed = confirmed;
            this.pendingStreak = 0;
        }
    }

    private final boolean initialConfirmed;
    private final int threshold;
    private final Map<Long, SlotTracker> trackers = new HashMap<>();

    /**
     * requires: none
     * effects:  constructs a debouncer starting unoccupied and requiring 3 consecutive observations
     */
    public OccupancyDebouncer() {
        this(false, DEFAULT_THRESHOLD);
    }

    /**
     * requires: threshold &gt;= 1
     * effects:  constructs a debouncer starting unoccupied and requiring {@code threshold} observations
     */
    public OccupancyDebouncer(int threshold) {
        this(false, threshold);
    }

    /**
     * requires: threshold &gt;= 1
     * effects:  constructs a debouncer starting in {@code initialConfirmed} with {@code threshold}
     */
    public OccupancyDebouncer(boolean initialConfirmed, int threshold) {
        // SC:PRECOND - reject non-positive confirmation threshold
        if (threshold < 1) {
            throw new IllegalArgumentException("threshold must be at least 1");
        }
        this.initialConfirmed = initialConfirmed;
        this.threshold = threshold;
        checkRep();
    }

    // SC:CHECKREP - ensures threshold >= 1 and every streak remains strictly below threshold
    private void checkRep() {
        // SC:ASSERT - internal invariant verified after construction and every state update
        assert threshold >= 1 : "threshold < 1: " + threshold;
        for (SlotTracker tracker : trackers.values()) {
            assert tracker.pendingStreak >= 0 && tracker.pendingStreak < threshold
                    : "invalid streak " + tracker.pendingStreak + " for threshold " + threshold;
        }
    }

    /**
     * requires: none
     * effects:  records one raw occupancy observation for the default slot and returns
     *           {@code Optional.of(newState)} iff the confirmed state changed on this observation
     */
    // SC:OVERLOAD - single-slot convenience overload
    // SC:OPTIONAL - empty result explicitly signals flicker/debounced no-op
    public synchronized Optional<Boolean> observe(boolean occupied) {
        return observe(DEFAULT_SLOT_ID, occupied);
    }

    /**
     * requires: none
     * effects:  records one raw occupancy observation for {@code slotId} and returns
     *           {@code Optional.of(newState)} iff {@code slotId}'s confirmed state changed
     */
    // SC:CONCURRENCY - synchronized access keeps per-slot streak and state transitions atomic
    // SC:OVERLOAD - slot-keyed overload used when tracking multiple lot slots
    public synchronized Optional<Boolean> observe(long slotId, boolean occupied) {
        SlotTracker tracker = trackers.computeIfAbsent(slotId, id -> new SlotTracker(initialConfirmed));
        Optional<Boolean> transition;
        if (occupied == tracker.confirmed) {
            tracker.pendingStreak = 0;
            transition = Optional.empty();
        } else {
            tracker.pendingStreak++;
            if (tracker.pendingStreak >= threshold) {
                tracker.confirmed = occupied;
                tracker.pendingStreak = 0;
                transition = Optional.of(occupied);
            } else {
                transition = Optional.empty();
            }
        }
        checkRep();
        return transition;
    }

    /**
     * requires: none
     * effects:  returns current confirmed occupancy state of the default slot
     */
    public synchronized boolean isOccupied() {
        return isOccupied(DEFAULT_SLOT_ID);
    }

    /**
     * requires: none
     * effects:  returns current confirmed occupancy state of {@code slotId}
     */
    public synchronized boolean isOccupied(long slotId) {
        SlotTracker tracker = trackers.get(slotId);
        return tracker == null ? initialConfirmed : tracker.confirmed;
    }

    /**
     * requires: none
     * effects:  returns current consecutive opposite-observation streak for the default slot
     */
    public synchronized int pendingStreak() {
        return pendingStreak(DEFAULT_SLOT_ID);
    }

    /**
     * requires: none
     * effects:  returns current consecutive opposite-observation streak for {@code slotId}
     */
    public synchronized int pendingStreak(long slotId) {
        SlotTracker tracker = trackers.get(slotId);
        return tracker == null ? 0 : tracker.pendingStreak;
    }

    /**
     * requires: none
     * effects:  returns required consecutive observations before state transitions
     */
    public int threshold() {
        return threshold;
    }
}
