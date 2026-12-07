package pk.edu.nust.mcs.parking.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.error.LotFullException;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;

@SpringBootTest
@ActiveProfiles("demo")
class SlotAllocationConcurrencyTest {

    @Autowired
    private EntryService entryService;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private ParkingSessionRepository sessions;

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private DecisionEventRepository decisionEvents;

    @Autowired
    private TransactionTemplate tx;

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> {
            alerts.deleteAll();
            decisionEvents.deleteAll();
            sessions.deleteAll();
            for (SlotEntity s : slots.findWithSectionByLotId(3L)) {
                s.setStatus(SlotStatus.FREE);
                slots.save(s);
            }
        });
    }

    @Test
    void twentyConcurrentThreadsContendingForLastFreeSlotYieldOneSuccessAndNineteenLotFull_TC10() throws Exception {
        long targetLotId = 3L;
        tx.executeWithoutResult(status -> {
            List<SlotEntity> lotSlots = slots.findWithSectionByLotId(targetLotId);
            assertThat(lotSlots).hasSize(40);
            for (int i = 0; i < 39; i++) {
                SlotEntity s = lotSlots.get(i);
                s.setStatus(SlotStatus.OCCUPIED);
                slots.save(s);
            }
            SlotEntity last = lotSlots.get(39);
            last.setStatus(SlotStatus.FREE);
            slots.save(last);
        });

        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger lotFullRejections = new AtomicInteger();
        List<Throwable> unexpectedErrors = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        entryService.enter(String.valueOf(targetLotId), PlateNumber.of("CON" + (100 + idx)));
                        successes.incrementAndGet();
                    } catch (LotFullException ex) {
                        lotFullRejections.incrementAndGet();
                    } catch (Throwable t) {
                        synchronized (unexpectedErrors) {
                            unexpectedErrors.add(t);
                        }
                    }
                    return null;
                }));
            }

            ready.await();
            start.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(lotFullRejections.get()).isEqualTo(19);
        assertThat(slots.countBySectionLotIdAndStatus(targetLotId, SlotStatus.FREE)).isZero();
        assertThat(sessions.findAll()).hasSize(1);
        assertThat(alerts.findAll().stream()
                .filter(a -> a.getLotId().equals(targetLotId) && a.getType() == AlertType.LOT_FULL))
                .hasSize(1);
    }
}
