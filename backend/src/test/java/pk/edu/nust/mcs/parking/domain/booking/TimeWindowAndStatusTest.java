package pk.edu.nust.mcs.parking.domain.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;

class TimeWindowAndStatusTest {

    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");

    @Test
    void adjacentHalfOpenWindowsDoNotOverlap_TC14() {
        TimeWindow first = new TimeWindow(NOW, NOW.plus(1, ChronoUnit.HOURS));
        TimeWindow second = new TimeWindow(NOW.plus(1, ChronoUnit.HOURS), NOW.plus(2, ChronoUnit.HOURS));

        assertThat(first.overlaps(second)).isFalse();
        assertThat(second.overlaps(first)).isFalse();
        assertThat(first.contains(NOW)).isTrue();
        assertThat(first.contains(NOW.plus(1, ChronoUnit.HOURS))).isFalse();
    }

    @Test
    void intersectingWindowsOverlap_TC15() {
        TimeWindow first = new TimeWindow(NOW, NOW.plus(1, ChronoUnit.HOURS));
        TimeWindow overlapping = new TimeWindow(NOW.plus(59, ChronoUnit.MINUTES), NOW.plus(2, ChronoUnit.HOURS));

        assertThat(first.overlaps(overlapping)).isTrue();
        assertThat(overlapping.overlaps(first)).isTrue();
    }

    @Test
    void enforcesDurationAndAdvanceBookingBoundaries() {
        Clock fixed = Clock.fixed(NOW, ZoneOffset.UTC);

        // Exactly 12h duration and exactly 7 days ahead -> accepted
        Instant sevenDaysAhead = NOW.plus(Duration.ofDays(7));
        TimeWindow maxWindow = TimeWindow.bookable(sevenDaysAhead, sevenDaysAhead.plus(12, ChronoUnit.HOURS), fixed);
        assertThat(maxWindow.duration()).isEqualTo(Duration.ofHours(12));

        // > 12h duration -> rejected
        assertThatThrownBy(() -> new TimeWindow(NOW, NOW.plus(12, ChronoUnit.HOURS).plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);

        // start == end or start > end -> rejected
        assertThatThrownBy(() -> new TimeWindow(NOW, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TimeWindow(NOW.plusSeconds(1), NOW)).isInstanceOf(IllegalArgumentException.class);

        // Past start or > 7 days ahead -> rejected
        assertThatThrownBy(() -> TimeWindow.bookable(NOW.minusSeconds(1), NOW.plus(1, ChronoUnit.HOURS), fixed))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TimeWindow.bookable(sevenDaysAhead.plusSeconds(1),
                sevenDaysAhead.plus(1, ChronoUnit.HOURS), fixed))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TimeWindow.bookable(NOW, NOW.plus(1, ChronoUnit.HOURS), (Clock) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TimeWindow.bookable(NOW, NOW.plus(1, ChronoUnit.HOURS), (java.time.Instant) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> maxWindow.overlaps(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> maxWindow.contains(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TimeWindow(null, NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void equalityAndBookingStatusTransitionsWork() {
        TimeWindow a = new TimeWindow(NOW, NOW.plus(1, ChronoUnit.HOURS));
        TimeWindow b = new TimeWindow(NOW, NOW.plus(1, ChronoUnit.HOURS));
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a.toString()).contains(NOW.toString());

        assertThat(BookingStatus.CONFIRMED.canMoveTo(BookingStatus.CHECKED_IN)).isTrue();
        assertThat(BookingStatus.CONFIRMED.canMoveTo(BookingStatus.CANCELLED)).isTrue();
        assertThat(BookingStatus.CONFIRMED.canMoveTo(BookingStatus.EXPIRED)).isTrue();
        assertThat(BookingStatus.CHECKED_IN.canMoveTo(BookingStatus.COMPLETED)).isTrue();
        assertThat(BookingStatus.COMPLETED.canMoveTo(BookingStatus.CANCELLED)).isFalse();
        assertThat(BookingStatus.EXPIRED.canMoveTo(BookingStatus.CONFIRMED)).isFalse();
        assertThat(BookingStatus.CONFIRMED.canMoveTo(null)).isFalse();
    }
}
