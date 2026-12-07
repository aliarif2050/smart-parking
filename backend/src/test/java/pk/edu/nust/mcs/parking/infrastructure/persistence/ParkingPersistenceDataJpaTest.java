package pk.edu.nust.mcs.parking.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;

@DataJpaTest
@Import(PersistenceMapper.class)
class ParkingPersistenceDataJpaTest {

    @Autowired
    private ParkingLotRepository lots;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private TariffRepository tariffs;

    @Autowired
    private BookingRepository bookings;

    @Autowired
    private ParkingSessionRepository sessions;

    @Autowired
    private FlaggedPlateRepository flaggedPlates;

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private VehicleFingerprintRepository fingerprints;

    @Autowired
    private DecisionEventRepository decisionEvents;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private ReceiptRepository receipts;

    @Autowired
    private VehicleRepository vehicles;

    @Autowired
    private UserRepository users;

    @Test
    void repositoriesPersistAndQueryFlywaySchemaCleanly() {
        List<ParkingLotEntity> activeLots = lots.findByActiveTrueOrderByIdAsc();
        assertThat(activeLots).hasSize(3);

        ParkingLotEntity saddar = lots.findByNameIgnoreCase("Saddar").orElseThrow();
        assertThat(tariffs.findFirstByLotIdOrderByIdAsc(saddar.getId())).isPresent();

        List<SlotEntity> freeSlots = slots.findByLotIdAndStatusForUpdate(saddar.getId(), SlotStatus.FREE);
        assertThat(freeSlots).hasSize(40);
        assertThat(freeSlots.getFirst().getDistanceRank()).isEqualTo(1);
        assertThat(freeSlots.getFirst().label()).isEqualTo("S1-01");

        UserEntity driver = users.save(new UserEntity(
                "Repo Test Driver", "repo.driver@test.local", "$2a$10$hash", Role.DRIVER, true, Instant.now()
        ));

        SlotEntity slot7 = freeSlots.get(6);
        Instant start = Instant.parse("2026-11-16T10:00:00Z");
        Instant end = Instant.parse("2026-11-16T11:00:00Z");
        bookings.save(new BookingEntity(
                driver.getId(), slot7, "ABC123", start, end, BookingStatus.CONFIRMED, Instant.now()
        ));

        // Half-open [10:00, 11:00) vs [11:00, 12:00) does not overlap (TC-14)
        assertThat(bookings.findBookedSlotIdsOverlapping(
                saddar.getId(), end, end.plusSeconds(3600)
        )).isEmpty();

        // [10:59, 12:00) overlaps (TC-15)
        assertThat(bookings.findBookedSlotIdsOverlapping(
                saddar.getId(), end.minusSeconds(60), end.plusSeconds(3600)
        )).containsExactly(slot7.getId());

        // Matching confirmed booking in window (TC-16)
        assertThat(bookings.findMatchingConfirmedInWindow(
                saddar.getId(), "ABC123", start.plusSeconds(300)
        )).hasSize(1);

        ParkingSessionEntity session = sessions.save(new ParkingSessionEntity(
                saddar.getId(), "ABC123", "TKT-REPO-01", slot7.getId(), null, null,
                start, null, null, SessionStatus.ACTIVE, null, "TEST", null
        ));
        assertThat(sessions.existsByLotIdAndPlateAndStatusIn(
                saddar.getId(), "ABC123", List.of(SessionStatus.ACTIVE)
        )).isTrue();

        VehicleFingerprint fp = new VehicleFingerprint(new float[]{0.5f, 0.5f, 0.7071f});
        VehicleFingerprintEntity fpEntity = fingerprints.save(new VehicleFingerprintEntity(
                session.getId(), null, PersistenceMapper.toBytes(fp), "vehicle-reid-0001"
        ));
        assertThat(PersistenceMapper.toFingerprint(
                fingerprints.findFirstBySessionIdOrderByIdDesc(session.getId()).orElseThrow().getVector()
        )).isEqualTo(fp);
        assertThat(fpEntity.getId()).isNotNull();

        flaggedPlates.save(new FlaggedPlateEntity("XYZ999", "Test flagged", true));
        assertThat(flaggedPlates.findByPlateAndActiveTrue("XYZ999")).isPresent();

        AlertEntity alert = alerts.save(new AlertEntity(
                saddar.getId(), AlertType.FLAGGED_PLATE, AlertSeverity.HIGH, "Test", session.getId(), start
        ));
        assertThat(alerts.findFirstByLotIdAndTypeAndSessionIdAndAcknowledgedAtIsNull(
                saddar.getId(), AlertType.FLAGGED_PLATE, session.getId()
        )).isPresent();
        assertThat(alert.getId()).isNotNull();

        DecisionEventEntity event = decisionEvents.save(new DecisionEventEntity(
                saddar.getId(), session.getId(), "ENTRY_ACCEPTED", "Accepted ABC123",
                "PlateVoter", "{\"rawReads\":[]}", start
        ));
        assertThat(decisionEvents.findById(event.getId())).isPresent();

        assertThat(bookings.existsOverlappingBooking(slot7.getId(), start, end)).isTrue();
        assertThat(bookings.existsOverlappingBooking(slot7.getId(), end, end.plusSeconds(3600))).isFalse();
        assertThat(bookings.findByUserIdWithSlotOrderByStartAtDesc(driver.getId())).hasSize(1);
        assertThat(bookings.findExpiredConfirmedBookings(start)).hasSize(1);

        vehicles.save(new VehicleEntity(driver.getId(), "ABC123", "CAR"));
        assertThat(vehicles.findByUserId(driver.getId())).hasSize(1);

        PaymentEntity pay = payments.save(new PaymentEntity(
                session.getId(), 13000L, "CARD_SIM", "SUCCEEDED", "SIM-GW-1", "idem-jpa-1", end
        ));
        assertThat(payments.findByIdempotencyKey("idem-jpa-1")).isPresent();

        receipts.save(new ReceiptEntity(pay.getId(), "RCP-JPA-001", end));
        assertThat(receipts.findByReceiptNo("RCP-JPA-001")).isPresent();
    }
}
