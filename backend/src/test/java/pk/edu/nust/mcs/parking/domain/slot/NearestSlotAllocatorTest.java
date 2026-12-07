package pk.edu.nust.mcs.parking.domain.slot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

class NearestSlotAllocatorTest {

    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void choosesLowestDistanceRankAmongFreeEligibleSlots() {
        SlotAllocator allocator = SlotAllocator.nearest(FIXED_CLOCK, Duration.ofHours(2));

        List<SlotCandidate> candidates = List.of(
                new SlotCandidate(3L, "S1-03", 3, SlotStatus.FREE),
                new SlotCandidate(1L, "S1-01", 1, SlotStatus.FREE),
                new SlotCandidate(2L, "S1-02", 2, SlotStatus.FREE),
                new SlotCandidate(4L, "S1-04", 0, SlotStatus.OCCUPIED)
        );

        assertThat(allocator.select(candidates))
                .isPresent()
                .get()
                .extracting(SlotCandidate::slotId)
                .isEqualTo(1L);
    }

    @Test
    void excludesSlotsWithBookingsStartingWithinTwoHoursBoundary() {
        SlotAllocator allocator = new NearestSlotAllocator(FIXED_CLOCK, Duration.ofHours(2));

        SlotCandidate bookedIn90Min = new SlotCandidate(1L, "S1-01", 1, SlotStatus.FREE, NOW.plus(90, ChronoUnit.MINUTES));
        SlotCandidate bookedAtExact2h = new SlotCandidate(2L, "S1-02", 2, SlotStatus.FREE, NOW.plus(2, ChronoUnit.HOURS));
        SlotCandidate bookedAfter2h = new SlotCandidate(3L, "S1-03", 3, SlotStatus.FREE, NOW.plus(2, ChronoUnit.HOURS).plusSeconds(1));

        assertThat(allocator.select(List.of(bookedIn90Min, bookedAtExact2h, bookedAfter2h)))
                .contains(bookedAfter2h);

        assertThat(allocator.select(List.of(bookedIn90Min, bookedAtExact2h))).isEmpty();
    }

    @Test
    void tiesBreakByLowestSlotIdAndInvalidInputsFailFast() {
        NearestSlotAllocator defaultAllocator = new NearestSlotAllocator();
        SlotCandidate s2 = new SlotCandidate(20L, "S2-01", 5, SlotStatus.FREE);
        SlotCandidate s1 = new SlotCandidate(10L, "S1-05", 5, SlotStatus.FREE);
        assertThat(defaultAllocator.select(List.of(s2, s1))).contains(s1);

        assertThat(SlotStatus.FREE.canAllocate()).isTrue();
        assertThat(SlotStatus.RESERVED.canAllocate()).isFalse();
        assertThat(SlotStatus.OCCUPIED.canAllocate()).isFalse();
        assertThat(SlotStatus.OUT_OF_SERVICE.canAllocate()).isFalse();

        assertThatThrownBy(() -> defaultAllocator.select(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SlotCandidate(0L, "S1-01", 1, SlotStatus.FREE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NearestSlotAllocator(FIXED_CLOCK, Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
