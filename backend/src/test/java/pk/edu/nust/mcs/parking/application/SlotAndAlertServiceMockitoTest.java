package pk.edu.nust.mcs.parking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pk.edu.nust.mcs.parking.application.AlertService.AlertView;
import pk.edu.nust.mcs.parking.application.SlotService.AllocatedSlot;
import pk.edu.nust.mcs.parking.application.SlotService.ObservationOutcome;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;

class SlotAndAlertServiceMockitoTest {

    private static final Instant NOW = Instant.parse("2026-11-15T11:30:00Z");

    private SlotRepository slots;
    private BookingRepository bookings;
    private ParkingSessionRepository sessions;
    private VehicleFingerprintRepository fingerprints;
    private AlertService alertService;
    private ExplanationService explanationService;
    private EventPublisher eventPublisher;
    private SlotService slotService;

    private ParkingLotEntity lot;
    private SectionEntity section;
    private SlotEntity slot1;
    private SlotEntity slot2;
    private SlotEntity slot3;

    @BeforeEach
    void setUp() {
        slots = mock(SlotRepository.class);
        bookings = mock(BookingRepository.class);
        sessions = mock(ParkingSessionRepository.class);
        fingerprints = mock(VehicleFingerprintRepository.class);
        alertService = mock(AlertService.class);
        explanationService = mock(ExplanationService.class);
        eventPublisher = mock(EventPublisher.class);

        slotService = new SlotService(
                slots, bookings, sessions, fingerprints, alertService, explanationService, eventPublisher,
                Clock.fixed(NOW, ZoneOffset.UTC), 2L, 0.70, 0.10
        );

        lot = new ParkingLotEntity("Saddar", "Bank Road", 33.5973, 73.0515, PlateFormat.PAKISTAN, true);
        ReflectionTestUtils.setField(lot, "id", 1L);
        section = new SectionEntity(lot, "S1");
        ReflectionTestUtils.setField(section, "id", 1L);
        slot1 = new SlotEntity(section, 1, 1, SlotStatus.FREE);
        ReflectionTestUtils.setField(slot1, "id", 1L);
        slot2 = new SlotEntity(section, 2, 2, SlotStatus.FREE);
        ReflectionTestUtils.setField(slot2, "id", 2L);
        slot3 = new SlotEntity(section, 3, 3, SlotStatus.FREE);
        ReflectionTestUtils.setField(slot3, "id", 3L);

        when(slots.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(slots.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(explanationService.recordDecision(anyLong(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    DecisionEventEntity ev = new DecisionEventEntity(
                            inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                            inv.getArgument(3), inv.getArgument(4), "{}", inv.getArgument(6)
                    );
                    ReflectionTestUtils.setField(ev, "id", 88L);
                    return ev;
                });
        when(alertService.raiseIfAbsent(anyLong(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> new AlertView(
                        99L, inv.getArgument(0), "Saddar", inv.getArgument(1),
                        inv.getArgument(2), inv.getArgument(3), inv.getArgument(4), NOW, null, null
                ));
    }

    @Test
    void allocatesLowestDistanceRankAmongFreeSlots_TC09() {
        when(bookings.findMatchingConfirmedInWindow(1L, "ABC123", NOW)).thenReturn(List.of());
        when(slots.findByLotIdAndStatusForUpdate(1L, SlotStatus.FREE)).thenReturn(List.of(slot3, slot1, slot2));
        when(bookings.findActiveConfirmedBookingsForSlots(any(), eq(NOW))).thenReturn(List.of());

        AllocatedSlot allocated = slotService.allocateNearestSlot(1L, new PlateNumber("ABC123"), NOW);
        assertThat(allocated.slot().getDistanceRank()).isEqualTo(1);
        assertThat(allocated.slot().getStatus()).isEqualTo(SlotStatus.RESERVED);
    }

    @Test
    void debouncerSuppressesFlicker_TC11_AndSingleWaitingRemapsWrongSlot_TC12() {
        when(slots.findByIdForUpdate(2L)).thenReturn(Optional.of(slot2));

        // Flicker: occupied, free, occupied -> no state change
        assertThat(slotService.recordObservation(2L, true, 0.85, NOW, null, "SIM").stateChanged()).isFalse();
        assertThat(slotService.recordObservation(2L, false, 0.10, NOW, null, "SIM").stateChanged()).isFalse();
        assertThat(slotService.recordObservation(2L, true, 0.85, NOW, null, "SIM").stateChanged()).isFalse();

        // 1 unparked session assigned to slot 1 parks in slot 2
        slot1.setStatus(SlotStatus.RESERVED);
        ParkingSessionEntity waiting = new ParkingSessionEntity(
                1L, "ABC123", "TKT-1", 1L, null, null, NOW.minusSeconds(60), null, null, SessionStatus.ACTIVE, null, "SIM", null
        );
        ReflectionTestUtils.setField(waiting, "id", 101L);
        when(sessions.findByLotIdAndStatusAndParkedAtIsNullOrderByEntryAtAscIdAsc(1L, SessionStatus.ACTIVE))
                .thenReturn(List.of(waiting));
        when(fingerprints.findBySessionIdIn(List.of(101L))).thenReturn(List.of());
        when(slots.findByIdForUpdate(1L)).thenReturn(Optional.of(slot1));

        slotService.recordObservation(2L, true, 0.88, NOW, null, "SIM");
        ObservationOutcome third = slotService.recordObservation(2L, true, 0.88, NOW, null, "SIM");

        assertThat(third.stateChanged()).isTrue();
        assertThat(third.resolution()).isEqualTo("REMAPPED_WRONG_SLOT");
        assertThat(third.sessionId()).isEqualTo(101L);
        assertThat(waiting.getActualSlotId()).isEqualTo(2L);
        assertThat(slot1.getStatus()).isEqualTo(SlotStatus.FREE);
        assertThat(slot2.getStatus()).isEqualTo(SlotStatus.OCCUPIED);
        verify(alertService).raiseIfAbsent(eq(1L), eq(AlertType.WRONG_SLOT), eq(AlertSeverity.MEDIUM), any(), eq(101L), eq(88L));
    }

    @Test
    void twoWaitingSessionsAskGuardOnLookAlikes_TC13_TC38_AndAutoRemapOnClearWinner_TC37() {
        slot1.setStatus(SlotStatus.RESERVED);
        slot3.setStatus(SlotStatus.RESERVED);
        ParkingSessionEntity w1 = new ParkingSessionEntity(
                1L, "ABC123", "TKT-1", 1L, null, null, NOW.minusSeconds(120), null, null, SessionStatus.ACTIVE, null, "SIM", null
        );
        ReflectionTestUtils.setField(w1, "id", 101L);
        ParkingSessionEntity w2 = new ParkingSessionEntity(
                1L, "XYZ789", "TKT-2", 3L, null, null, NOW.minusSeconds(60), null, null, SessionStatus.ACTIVE, null, "SIM", null
        );
        ReflectionTestUtils.setField(w2, "id", 102L);

        when(slots.findByIdForUpdate(2L)).thenReturn(Optional.of(slot2));
        when(slots.findByIdForUpdate(1L)).thenReturn(Optional.of(slot1));
        when(sessions.findByLotIdAndStatusAndParkedAtIsNullOrderByEntryAtAscIdAsc(1L, SessionStatus.ACTIVE))
                .thenReturn(List.of(w1, w2));

        // TC-13 / TC-38: look-alike vectors -> AskGuard, no automatic remap
        VehicleFingerprint fp1 = new VehicleFingerprint(new float[]{1.0f, 0.0f, 0.0f});
        VehicleFingerprint fp2 = new VehicleFingerprint(new float[]{0.99f, 0.10f, 0.0f});
        when(fingerprints.findBySessionIdIn(List.of(101L, 102L))).thenReturn(List.of(
                new VehicleFingerprintEntity(101L, null, PersistenceMapper.toBytes(fp1), "reid"),
                new VehicleFingerprintEntity(102L, null, PersistenceMapper.toBytes(fp2), "reid")
        ));

        slotService.recordObservation(2L, true, 0.9, NOW, new float[]{1.0f, 0.05f, 0.0f}, "SIM");
        slotService.recordObservation(2L, true, 0.9, NOW, new float[]{1.0f, 0.05f, 0.0f}, "SIM");
        ObservationOutcome ambiguous = slotService.recordObservation(2L, true, 0.9, NOW, new float[]{1.0f, 0.05f, 0.0f}, "SIM");

        assertThat(ambiguous.resolution()).isEqualTo("GUARD_DECISION_REQUIRED");
        assertThat(ambiguous.sessionId()).isNull();
        assertThat(w1.getActualSlotId()).isNull();
        assertThat(w2.getActualSlotId()).isNull();

        // TC-37: clear winner -> automatic remap
        slot2.setStatus(SlotStatus.FREE);
        SlotService freshSlotService = new SlotService(
                slots, bookings, sessions, fingerprints, alertService, explanationService, eventPublisher,
                Clock.fixed(NOW, ZoneOffset.UTC), 2L, 0.70, 0.10
        );
        VehicleFingerprint fpDistinct2 = new VehicleFingerprint(new float[]{0.0f, 1.0f, 0.0f});
        when(fingerprints.findBySessionIdIn(List.of(101L, 102L))).thenReturn(List.of(
                new VehicleFingerprintEntity(101L, null, PersistenceMapper.toBytes(fp1), "reid"),
                new VehicleFingerprintEntity(102L, null, PersistenceMapper.toBytes(fpDistinct2), "reid")
        ));
        freshSlotService.recordObservation(2L, true, 0.9, NOW, new float[]{0.98f, 0.10f, 0.0f}, "SIM");
        freshSlotService.recordObservation(2L, true, 0.9, NOW, new float[]{0.98f, 0.10f, 0.0f}, "SIM");
        ObservationOutcome matched = freshSlotService.recordObservation(2L, true, 0.9, NOW, new float[]{0.98f, 0.10f, 0.0f}, "SIM");

        assertThat(matched.resolution()).isEqualTo("REMAPPED_WRONG_SLOT");
        assertThat(matched.sessionId()).isEqualTo(101L);
        assertThat(w1.getActualSlotId()).isEqualTo(2L);
    }

    @Test
    void alertServiceDeduplicatesUnacknowledgedLotFullAlerts_TC24() {
        AlertRepository alertRepo = mock(AlertRepository.class);
        ParkingLotRepository lotRepo = mock(ParkingLotRepository.class);
        ParkingSessionRepository sessionRepo = mock(ParkingSessionRepository.class);
        EventPublisher pub = mock(EventPublisher.class);
        AlertService service = new AlertService(alertRepo, lotRepo, sessionRepo, pub, Clock.fixed(NOW, ZoneOffset.UTC), 12L);

        when(lotRepo.findById(1L)).thenReturn(Optional.of(lot));
        AlertEntity existing = new AlertEntity(1L, AlertType.LOT_FULL, AlertSeverity.MEDIUM, "Full", null, NOW);
        ReflectionTestUtils.setField(existing, "id", 55L);
        when(alertRepo.findFirstByLotIdAndTypeAndAcknowledgedAtIsNull(1L, AlertType.LOT_FULL))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(alertRepo.save(any())).thenReturn(existing);

        AlertView first = service.raiseIfAbsent(1L, AlertType.LOT_FULL, null, "Full", null, 1L);
        AlertView second = service.raiseIfAbsent(1L, AlertType.LOT_FULL, null, "Full", null, 2L);

        assertThat(first.id()).isEqualTo(55L);
        assertThat(second.id()).isEqualTo(55L);
        verify(alertRepo).save(any());
    }
}
