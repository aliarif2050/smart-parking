package pk.edu.nust.mcs.parking.domain.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.booking.TimeWindow;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;

class EventLogAndParkingEventTest {

    private static final Instant T0 = Instant.parse("2026-11-15T11:30:00Z");

    @Test
    void describesAllSealedParkingEventTypesAndFiltersViaCheckedCast() {
        PlateNumber plate = PlateNumber.of("ABC123");
        List<ParkingEvent> all = List.of(
                new ParkingEvent.VehicleEntered(1L, 10L, plate, 7L, T0),
                new ParkingEvent.VehicleExited(1L, 10L, plate, Money.ofRupees(130), T0.plusSeconds(60)),
                new ParkingEvent.SlotChanged(1L, 7L, SlotStatus.OCCUPIED, 10L, T0.plusSeconds(10)),
                new ParkingEvent.WrongSlotRemapped(1L, 10L, 7L, 2L, 0.95, T0.plusSeconds(20)),
                new ParkingEvent.BookingConfirmed(1L, 21L, 7L, plate, new TimeWindow(T0, T0.plusSeconds(3600)), T0),
                new ParkingEvent.AlertRaised(1L, AlertType.WRONG_SLOT, AlertSeverity.MEDIUM, "moved", 10L, T0),
                new ParkingEvent.AlertAcknowledged(1L, 15L, 2L, T0.plusSeconds(30))
        );

        EventLog<ParkingEvent> log = new EventLog<>();
        for (ParkingEvent e : all) {
            log.add(e);
            assertThat(ParkingEvent.describe(e)).isNotBlank();
            assertThat(e.lotId()).isEqualTo(1L);
            assertThat(e.occurredAt()).isNotNull();
        }

        assertThat(log.size()).isEqualTo(7);
        assertThat(log.eventsOfType(ParkingEvent.WrongSlotRemapped.class)).hasSize(1);
        assertThat(log.eventsOfType(ParkingEvent.AlertRaised.class)).hasSize(1);
        assertThat(log.snapshot()).hasSize(7);

        assertThatThrownBy(() -> log.add(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> log.eventsOfType(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParkingEvent.describe(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void eventLogIsThreadSafeUnderConcurrentWrites() throws InterruptedException {
        EventLog<ParkingEvent> log = new EventLog<>();
        int threads = 8;
        int perThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            final long idBase = t * 100L + 1L;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        log.add(new ParkingEvent.SlotChanged(1L, idBase + i, SlotStatus.FREE, null, T0));
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(log.size()).isEqualTo(threads * perThread);
        assertThat(log.eventsOfType(ParkingEvent.SlotChanged.class)).hasSize(threads * perThread);
    }
}
