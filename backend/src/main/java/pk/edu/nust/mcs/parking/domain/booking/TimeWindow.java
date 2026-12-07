package pk.edu.nust.mcs.parking.domain.booking;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Immutable half-open booking time interval {@code [start, end)} of up to 12 hours.
 *
 * <p>AF(start, end) = the half-open time interval {@code [start, end)} in UTC.
 * RI: {@code start != null && end != null && start.isBefore(end)} and
 * {@code Duration.between(start, end) <= 12 hours}.
 * Safety from rep exposure: fields are private final immutable {@link Instant} values.
 */
// SC:AF-RI - defines AF, RI, and rep-exposure safety for TimeWindow
// SC:IMMUTABLE - final class with private final Instant fields
public final class TimeWindow {

    public static final Duration MAX_DURATION = Duration.ofHours(12);
    public static final Duration MAX_ADVANCE = Duration.ofDays(7);

    private final Instant start;
    private final Instant end;

    /**
     * requires: start and end are non-null, {@code start.isBefore(end)}, and
     *           {@code Duration.between(start, end) <= 12 hours}
     * effects:  constructs a half-open {@link TimeWindow} {@code [start, end)}
     */
    public TimeWindow(Instant start, Instant end) {
        // SC:PRECOND - validate public window bounds at entry
        if (start == null || end == null) {
            throw new IllegalArgumentException("start and end are required");
        }
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("start must be strictly before end");
        }
        if (Duration.between(start, end).compareTo(MAX_DURATION) > 0) {
            throw new IllegalArgumentException("booking duration must not exceed 12 hours");
        }
        this.start = start;
        this.end = end;
        checkRep();
    }

    // SC:CHECKREP - verifies internal interval invariant after construction
    private void checkRep() {
        // SC:ASSERT - public constructor already checked bounds; failure implies internal error
        assert start != null && end != null && start.isBefore(end) : "invalid window bounds";
        assert Duration.between(start, end).compareTo(MAX_DURATION) <= 0 : "window exceeds 12h";
    }

    /**
     * requires: start, end, and clock are non-null; {@code start >= now} and {@code start <= now + 7 days}
     * effects:  constructs a bookable {@link TimeWindow} validated against {@code clock.instant()}
     */
    // SC:OVERLOAD - clock-injected factory enforces 7-day advance booking horizon
    public static TimeWindow bookable(Instant start, Instant end, Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        return bookable(start, end, clock.instant());
    }

    /**
     * requires: start, end, and now are non-null; {@code start >= now} and {@code start <= now + 7 days}
     * effects:  constructs a bookable {@link TimeWindow} validated against reference instant {@code now}
     */
    // SC:OVERLOAD - explicit instant variant for deterministic boundary checks
    public static TimeWindow bookable(Instant start, Instant end, Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("reference time is required");
        }
        TimeWindow window = new TimeWindow(start, end);
        if (start.isBefore(now)) {
            throw new IllegalArgumentException("booking start must not be in the past");
        }
        if (start.isAfter(now.plus(MAX_ADVANCE))) {
            throw new IllegalArgumentException("booking start must be within 7 days");
        }
        return window;
    }

    /**
     * requires: none
     * effects:  returns inclusive window start instant
     */
    public Instant start() {
        return start;
    }

    /**
     * requires: none
     * effects:  returns exclusive window end instant
     */
    public Instant end() {
        return end;
    }

    /**
     * requires: none
     * effects:  returns positive duration {@code end - start}
     */
    public Duration duration() {
        return Duration.between(start, end);
    }

    /**
     * requires: other is non-null
     * effects:  returns true iff half-open intervals {@code [this.start, this.end)} and
     *           {@code [other.start, other.end)} intersect (adjacent windows do not overlap)
     */
    // SC:SPEC - half-open interval overlap contract (TC-14 / TC-15)
    public boolean overlaps(TimeWindow other) {
        if (other == null) {
            throw new IllegalArgumentException("other window must not be null");
        }
        return start.isBefore(other.end) && other.start.isBefore(end);
    }

    /**
     * requires: instant is non-null
     * effects:  returns true iff {@code start <= instant < end}
     */
    public boolean contains(Instant instant) {
        if (instant == null) {
            throw new IllegalArgumentException("instant must not be null");
        }
        return !instant.isBefore(start) && instant.isBefore(end);
    }

    /**
     * requires: none
     * effects:  returns true iff {@code obj} is a {@link TimeWindow} with identical start and end
     */
    // SC:EQUALS - value equality for booking windows
    @Override
    public boolean equals(Object obj) {
        // SC:CAST-DOWN - pattern instanceof avoids explicit cast and handles null safely
        return obj instanceof TimeWindow other && start.equals(other.start) && end.equals(other.end);
    }

    /**
     * requires: none
     * effects:  returns hash code consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return 31 * start.hashCode() + end.hashCode();
    }

    /**
     * requires: none
     * effects:  returns ISO interval representation {@code [start, end)}
     */
    @Override
    public String toString() {
        return "[" + start + ", " + end + ")";
    }
}
