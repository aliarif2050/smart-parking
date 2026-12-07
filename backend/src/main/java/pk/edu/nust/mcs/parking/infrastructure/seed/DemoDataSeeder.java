package pk.edu.nust.mcs.parking.infrastructure.seed;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffPolicy;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;

/**
 * Seeds deterministic 60-day simulated parking history and demo watchlist plates
 * exclusively under the {@code demo} profile.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements SmartInitializingSingleton {

    public static final String DEMO_FLAGGED_PLATE = "BAD999";
    public static final int HISTORY_DAYS = 60;
    private static final long SEED_PRNG = 42L;
    private static final ZoneId KARACHI = PersistenceMapper.BUSINESS_ZONE;

    private static final List<String> REPEAT_COMMUTER_PLATES = List.of(
            "ICT101", "ICT204", "ICT318", "ICT409", "ICT512", "ICT615", "ICT721", "ICT834",
            "LEA110", "LEA224", "LEA339", "LEA442", "LEA556", "LEA668", "LEA771", "LEA885",
            "RWP107", "RWP219", "RWP326", "RWP438", "RWP549", "RWP652", "RWP764", "RWP873",
            "ISB112", "ISB235", "ISB347", "ISB458", "ISB569", "ISB674"
    );

    private final FlaggedPlateRepository flaggedPlates;
    private final ParkingLotRepository lots;
    private final SlotRepository slots;
    private final TariffRepository tariffs;
    private final ParkingSessionRepository sessions;
    private final PaymentRepository payments;
    private final ReceiptRepository receipts;
    private final BookingRepository bookings;
    private final AlertRepository alerts;
    private final DecisionEventRepository decisionEvents;
    private final PlateReadRepository plateReads;
    private final VehicleFingerprintRepository fingerprints;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public DemoDataSeeder(
            FlaggedPlateRepository flaggedPlates,
            ParkingLotRepository lots,
            SlotRepository slots,
            TariffRepository tariffs,
            ParkingSessionRepository sessions,
            PaymentRepository payments,
            ReceiptRepository receipts,
            BookingRepository bookings,
            AlertRepository alerts,
            DecisionEventRepository decisionEvents,
            PlateReadRepository plateReads,
            VehicleFingerprintRepository fingerprints,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.flaggedPlates = flaggedPlates;
        this.lots = lots;
        this.slots = slots;
        this.tariffs = tariffs;
        this.sessions = sessions;
        this.payments = payments;
        this.receipts = receipts;
        this.bookings = bookings;
        this.alerts = alerts;
        this.decisionEvents = decisionEvents;
        this.plateReads = plateReads;
        this.fingerprints = fingerprints;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Override
    public void afterSingletonsInstantiated() {
        seedAll();
    }

    public void seedAll() {
        transactionTemplate.executeWithoutResult(status -> {
            seedFlaggedPlatesIfAbsent();
            if (sessions.countByStatus(SessionStatus.CLOSED) == 0) {
                seedSixtyDayHistory();
            }
        });
    }

    /**
     * Clears transactional demo records, resets slots to {@code FREE}, and restores
     * deterministic 60-day history and demo flagged plates.
     */
    public void resetDemoData() {
        transactionTemplate.executeWithoutResult(status -> {
            receipts.deleteAllInBatch();
            payments.deleteAllInBatch();
            alerts.deleteAllInBatch();
            decisionEvents.deleteAllInBatch();
            plateReads.deleteAllInBatch();
            fingerprints.deleteAllInBatch();
            sessions.deleteAllInBatch();
            bookings.deleteAllInBatch();

            List<SlotEntity> allSlots = slots.findAll();
            for (SlotEntity s : allSlots) {
                s.setStatus(SlotStatus.FREE);
            }
            slots.saveAll(allSlots);

            seedFlaggedPlatesIfAbsent();
            seedSixtyDayHistory();
        });
    }

    private void seedFlaggedPlatesIfAbsent() {
        if (flaggedPlates.findByPlate(DEMO_FLAGGED_PLATE).isEmpty()) {
            flaggedPlates.save(new FlaggedPlateEntity(
                    DEMO_FLAGGED_PLATE,
                    "Demo security watchlist vehicle (TC-23)",
                    true
            ));
        }
    }

    private void seedSixtyDayHistory() {
        List<ParkingLotEntity> activeLots = lots.findByActiveTrueOrderByIdAsc();
        if (activeLots.isEmpty()) {
            return;
        }
        List<Long> lotIds = activeLots.stream().map(ParkingLotEntity::getId).toList();
        Map<Long, List<SlotEntity>> slotsByLot = slots.findWithSectionByLotIdIn(lotIds).stream()
                .collect(Collectors.groupingBy(s -> s.getSection().getLot().getId()));
        Map<Long, TariffEntity> tariffByLot = tariffs.findByLotIdIn(lotIds).stream()
                .collect(Collectors.toMap(t -> t.getLot().getId(), t -> t, (a, b) -> a));

        Random rng = new Random(SEED_PRNG);
        Instant now = clock.instant();
        LocalDate todayKarachi = now.atZone(KARACHI).toLocalDate();

        List<ParkingSessionEntity> sessionBatch = new ArrayList<>();
        List<Money> sessionFees = new ArrayList<>();
        List<String> paymentMethods = new ArrayList<>();
        long sequence = 1L;

        for (int daysAgo = HISTORY_DAYS; daysAgo >= 1; daysAgo--) {
            LocalDate day = todayKarachi.minusDays(daysAgo);
            boolean weekend = day.getDayOfWeek().getValue() >= 6;
            for (ParkingLotEntity lot : activeLots) {
                List<SlotEntity> lotSlots = slotsByLot.getOrDefault(lot.getId(), List.of());
                TariffEntity tariffEntity = tariffByLot.get(lot.getId());
                if (lotSlots.isEmpty() || tariffEntity == null) {
                    continue;
                }
                TariffPolicy policy = PersistenceMapper.toDomain(tariffEntity);
                int visitsToday = weekend ? (4 + rng.nextInt(3)) : (6 + rng.nextInt(5));

                for (int v = 0; v < visitsToday; v++) {
                    int entryHour = pickEntryHour(rng, weekend);
                    int entryMin = rng.nextInt(55);
                    ZonedDateTime entryLocal = ZonedDateTime.of(day, LocalTime.of(entryHour, entryMin), KARACHI);
                    Instant entryAt = entryLocal.toInstant();
                    int dwellMinutes = 25 + rng.nextInt(175); // 25..199 minutes
                    Instant exitAt = entryAt.plusSeconds(dwellMinutes * 60L);
                    if (!exitAt.isBefore(now.minusSeconds(60))) {
                        exitAt = now.minusSeconds(60);
                        if (!exitAt.isAfter(entryAt)) {
                            continue;
                        }
                    }

                    SlotEntity chosenSlot = lotSlots.get(rng.nextInt(lotSlots.size()));
                    String plate = pickPlate(rng, sequence);
                    Money fee = policy.feeFor(entryAt, exitAt);

                    sessionBatch.add(new ParkingSessionEntity(
                            lot.getId(),
                            plate,
                            "TKT-SEED-%d-%06d".formatted(lot.getId(), sequence),
                            chosenSlot.getId(),
                            chosenSlot.getId(),
                            null,
                            entryAt,
                            entryAt.plusSeconds(45),
                            exitAt,
                            SessionStatus.CLOSED,
                            fee.paisa(),
                            "SIMULATED",
                            null
                    ));
                    sessionFees.add(fee);
                    paymentMethods.add(rng.nextBoolean() ? "CARD_SIM" : "WALLET_SIM");
                    sequence++;
                }
            }
        }

        List<ParkingSessionEntity> savedSessions = sessions.saveAll(sessionBatch);
        List<PaymentEntity> paymentBatch = new ArrayList<>();
        List<Instant> paymentTimes = new ArrayList<>();
        for (int i = 0; i < savedSessions.size(); i++) {
            ParkingSessionEntity saved = savedSessions.get(i);
            Money fee = sessionFees.get(i);
            if (fee.paisa() > 0) {
                paymentBatch.add(new PaymentEntity(
                        saved.getId(),
                        fee.paisa(),
                        paymentMethods.get(i),
                        "SUCCEEDED",
                        "SIM-SEED-%06d".formatted(i + 1),
                        "SEED-KEY-%06d".formatted(i + 1),
                        saved.getExitAt()
                ));
                paymentTimes.add(saved.getExitAt());
            }
        }

        List<PaymentEntity> savedPayments = payments.saveAll(paymentBatch);
        List<ReceiptEntity> receiptBatch = new ArrayList<>(savedPayments.size());
        for (int i = 0; i < savedPayments.size(); i++) {
            PaymentEntity payment = savedPayments.get(i);
            receiptBatch.add(new ReceiptEntity(
                    payment.getId(),
                    "RCP-SEED-%06d".formatted(i + 1),
                    paymentTimes.get(i)
            ));
        }
        receipts.saveAll(receiptBatch);
    }

    private static int pickEntryHour(Random rng, boolean weekend) {
        int roll = rng.nextInt(100);
        if (!weekend) {
            if (roll < 42) {
                return 16 + rng.nextInt(5); // Evening peak 16:00-20:59 PKT
            }
            if (roll < 82) {
                return 9 + rng.nextInt(7); // Workday 09:00-15:59 PKT
            }
            return rng.nextInt(24);
        }
        if (roll < 55) {
            return 13 + rng.nextInt(9);
        }
        return rng.nextInt(24);
    }

    private static String pickPlate(Random rng, long seq) {
        if (rng.nextInt(100) < 62) {
            return REPEAT_COMMUTER_PLATES.get(rng.nextInt(REPEAT_COMMUTER_PLATES.size()));
        }
        String[] prefixes = {"LHR", "KHI", "PES", "QTA"};
        String prefix = prefixes[(int) (seq % prefixes.length)];
        int num = 1000 + (int) ((seq * 37) % 8999);
        return prefix + num;
    }
}
