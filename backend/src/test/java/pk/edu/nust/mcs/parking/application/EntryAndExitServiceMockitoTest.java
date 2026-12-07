package pk.edu.nust.mcs.parking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.application.AlertService.AlertView;
import pk.edu.nust.mcs.parking.application.EntryService.EntryCameraOutcome;
import pk.edu.nust.mcs.parking.application.ExitService.ExitCameraOutcome;
import pk.edu.nust.mcs.parking.application.ExitService.ExitManualOutcome;
import pk.edu.nust.mcs.parking.application.SlotService.AllocatedSlot;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.GateDisplayUpdate;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.LotFullException;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;
import pk.edu.nust.mcs.parking.infrastructure.qr.QrTicketGenerator;

class EntryAndExitServiceMockitoTest {

    private static final Instant NOW = Instant.parse("2026-11-15T13:30:00Z");

    private PlateRecognizer plateRecognizer;
    private LotQueryService lotQueryService;
    private ParkingSessionRepository sessions;
    private PlateReadRepository plateReads;
    private FlaggedPlateRepository flaggedPlates;
    private SlotRepository slots;
    private TariffRepository tariffs;
    private BookingRepository bookings;
    private SlotService slotService;
    private AlertService alertService;
    private ExplanationService explanationService;
    private EventPublisher eventPublisher;
    private EntryService entryService;
    private ExitService exitService;

    private ParkingLotEntity lot;
    private SlotEntity slot1;
    private SlotEntity slot4;

    @BeforeEach
    void setUp() {
        plateRecognizer = mock(PlateRecognizer.class);
        lotQueryService = mock(LotQueryService.class);
        sessions = mock(ParkingSessionRepository.class);
        plateReads = mock(PlateReadRepository.class);
        flaggedPlates = mock(FlaggedPlateRepository.class);
        slots = mock(SlotRepository.class);
        tariffs = mock(TariffRepository.class);
        bookings = mock(BookingRepository.class);
        slotService = mock(SlotService.class);
        alertService = mock(AlertService.class);
        explanationService = mock(ExplanationService.class);
        eventPublisher = mock(EventPublisher.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        TransactionTemplate txTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                TransactionStatus status = new SimpleTransactionStatus();
                return action.doInTransaction(status);
            }
        };

        entryService = new EntryService(
                plateRecognizer, lotQueryService, sessions, plateReads, flaggedPlates, slots,
                slotService, alertService, explanationService, eventPublisher, new QrTicketGenerator(), txTemplate, clock
        );
        exitService = new ExitService(
                plateRecognizer, lotQueryService, sessions, plateReads, slots, tariffs, bookings,
                slotService, alertService, explanationService, eventPublisher, txTemplate, clock
        );

        lot = new ParkingLotEntity("Saddar", "Bank Road", 33.5973, 73.0515, PlateFormat.PAKISTAN, true);
        ReflectionTestUtils.setField(lot, "id", 1L);
        SectionEntity section = new SectionEntity(lot, "S1");
        ReflectionTestUtils.setField(section, "id", 1L);
        slot1 = new SlotEntity(section, 1, 1, SlotStatus.RESERVED);
        ReflectionTestUtils.setField(slot1, "id", 1L);
        slot4 = new SlotEntity(section, 4, 4, SlotStatus.RESERVED);
        ReflectionTestUtils.setField(slot4, "id", 4L);

        when(lotQueryService.resolveLotByGateId("1")).thenReturn(lot);
        when(explanationService.recordDecision(anyLong(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    DecisionEventEntity ev = new DecisionEventEntity(
                            inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                            inv.getArgument(3), inv.getArgument(4), "{}", inv.getArgument(6)
                    );
                    ReflectionTestUtils.setField(ev, "id", 41L);
                    return ev;
                });
        when(sessions.save(any())).thenAnswer(inv -> {
            ParkingSessionEntity entity = inv.getArgument(0);
            if (entity.getId() == null) {
                ReflectionTestUtils.setField(entity, "id", 101L);
            }
            return entity;
        });
        when(alertService.raiseIfAbsent(anyLong(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> new AlertView(
                        77L, inv.getArgument(0), "Saddar", inv.getArgument(1),
                        inv.getArgument(2), inv.getArgument(3), inv.getArgument(4), NOW, null, null
                ));
    }

    @Test
    void entryAcceptsHighConfidenceAndBoundary080_TC01_TC03() throws PlateRecognitionException {
        when(plateRecognizer.recognize(any())).thenReturn(List.of(new RecognizedRead("abc-123", 0.95, null, 0L)));
        when(sessions.existsByLotIdAndPlateAndStatusIn(eq(1L), eq("ABC123"), any())).thenReturn(false);
        when(slotService.allocateNearestSlot(1L, new PlateNumber("ABC123"), NOW))
                .thenReturn(new AllocatedSlot(slot1, null, false));
        when(flaggedPlates.findByPlateAndActiveTrue("ABC123")).thenReturn(Optional.empty());
        when(slots.countBySectionLotIdAndStatus(1L, SlotStatus.FREE)).thenReturn(39L);

        EntryCameraOutcome outcome = entryService.enter("1", CapturedFrame.ofSimulated("1", "abc-123", 0.95));
        assertThat(outcome.outcome()).isEqualTo("ACCEPTED");
        assertThat(outcome.normalisedPlate()).isEqualTo("ABC123");
        assertThat(outcome.session().assignedSlotLabel()).isEqualTo("S1-01");

        ArgumentCaptor<GateDisplayUpdate> displayCaptor = ArgumentCaptor.forClass(GateDisplayUpdate.class);
        verify(eventPublisher).publishGateDisplay(displayCaptor.capture());
        assertThat(displayCaptor.getValue().maskedPlate()).isEqualTo("A**-123");
        assertThat(displayCaptor.getValue().slotLabel()).isEqualTo("S1 - Slot 01");

        // Boundary 0.80 (TC-03)
        when(plateRecognizer.recognize(any())).thenReturn(List.of(new RecognizedRead("xyz-456", 0.80, null, 0L)));
        when(sessions.existsByLotIdAndPlateAndStatusIn(eq(1L), eq("XYZ456"), any())).thenReturn(false);
        when(slotService.allocateNearestSlot(1L, new PlateNumber("XYZ456"), NOW))
                .thenReturn(new AllocatedSlot(slot4, null, false));
        when(flaggedPlates.findByPlateAndActiveTrue("XYZ456")).thenReturn(Optional.empty());

        EntryCameraOutcome boundaryOutcome = entryService.enter("1", CapturedFrame.ofSimulated("1", "xyz-456", 0.80));
        assertThat(boundaryOutcome.outcome()).isEqualTo("ACCEPTED");
        assertThat(boundaryOutcome.normalisedPlate()).isEqualTo("XYZ456");
    }

    @Test
    void entryRejects079AndRaisesMisreadAlert_TC02() throws PlateRecognitionException {
        when(plateRecognizer.recognize(any())).thenReturn(List.of(new RecognizedRead("A8?-12", 0.79, null, 0L)));

        EntryCameraOutcome outcome = entryService.enter("1", CapturedFrame.ofSimulated("1", "A8?-12", 0.79));

        assertThat(outcome.outcome()).isEqualTo("MANUAL_REQUIRED");
        assertThat(outcome.normalisedPlate()).isNull();
        assertThat(outcome.session()).isNull();
        assertThat(outcome.alertId()).isEqualTo(77L);
        verify(slotService, never()).allocateNearestSlot(anyLong(), any(), any());
        verify(alertService).raiseIfAbsent(eq(1L), eq(AlertType.MISREAD_PLATE), eq(AlertSeverity.MEDIUM), any(), eq(null), eq(41L));
    }

    @Test
    void entryRejectsDuplicateActiveSession_TC04_andRaisesFlaggedAndLotFull_TC23_TC24() throws PlateRecognitionException {
        when(sessions.existsByLotIdAndPlateAndStatusIn(eq(1L), eq("ABC123"), any())).thenReturn(true);
        assertThatThrownBy(() -> entryService.enter("1", new PlateNumber("ABC123")))
                .isInstanceOf(DuplicateResourceException.class);

        when(plateRecognizer.recognize(any())).thenReturn(List.of(new RecognizedRead("BAD-999", 0.96, null, 0L)));
        when(sessions.existsByLotIdAndPlateAndStatusIn(eq(1L), eq("BAD999"), any())).thenReturn(false);
        when(slotService.allocateNearestSlot(1L, new PlateNumber("BAD999"), NOW))
                .thenReturn(new AllocatedSlot(slot1, null, false));
        when(flaggedPlates.findByPlateAndActiveTrue("BAD999"))
                .thenReturn(Optional.of(new FlaggedPlateEntity("BAD999", "Watchlist", true)));
        when(slots.countBySectionLotIdAndStatus(1L, SlotStatus.FREE)).thenReturn(0L);

        EntryCameraOutcome flaggedOutcome = entryService.enter("1", CapturedFrame.ofSimulated("1", "BAD-999", 0.96));
        assertThat(flaggedOutcome.flagged()).isTrue();
        verify(alertService).raiseIfAbsent(eq(1L), eq(AlertType.FLAGGED_PLATE), eq(AlertSeverity.HIGH), any(), eq(101L), eq(41L));
        verify(alertService).raiseIfAbsent(eq(1L), eq(AlertType.LOT_FULL), eq(AlertSeverity.MEDIUM), any(), eq(null), eq(41L));

        when(slotService.allocateNearestSlot(1L, new PlateNumber("NEW111"), NOW)).thenThrow(new LotFullException(1L));
        when(sessions.existsByLotIdAndPlateAndStatusIn(eq(1L), eq("NEW111"), any())).thenReturn(false);
        assertThatThrownBy(() -> entryService.enter("1", new PlateNumber("NEW111")))
                .isInstanceOf(LotFullException.class);
    }

    @Test
    void exitResolvesUniqueFuzzy_TC05_RefusesAmbiguous_TC06_AndSupportsQrTicket_TC07() throws PlateRecognitionException {
        Instant entryAt = NOW.minusSeconds(7200); // 16:30 PKT -> 18:30 PKT = Rs 130
        ParkingSessionEntity s1 = new ParkingSessionEntity(
                1L, "ABC123", "TKT-1-AAA", 1L, null, null, entryAt, null, null, SessionStatus.ACTIVE, null, "SIMULATED", null
        );
        ReflectionTestUtils.setField(s1, "id", 101L);

        TariffEntity peakTariff = new TariffEntity(
                lot, TariffType.PEAK, 5000, 8000L, LocalTime.of(17, 0), LocalTime.of(21, 0), 10
        );
        SlotEntity freedSlot1 = new SlotEntity(slot1.getSection(), 1, 1, SlotStatus.FREE);
        ReflectionTestUtils.setField(freedSlot1, "id", 1L);
        when(tariffs.findFirstByLotIdOrderByIdAsc(1L)).thenReturn(Optional.of(peakTariff));
        when(slotService.releaseSlotForExit(1L, 1L, 101L)).thenReturn(freedSlot1);
        when(slots.findById(1L)).thenReturn(Optional.of(slot1));
        when(slots.findById(4L)).thenReturn(Optional.of(slot4));

        // TC-05: unique distance-1 fuzzy match
        when(plateRecognizer.recognize(any())).thenReturn(List.of(new RecognizedRead("ABC-128", 0.91, null, 0L)));
        when(sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(1L, SessionStatus.ACTIVE)).thenReturn(List.of(s1));

        ExitCameraOutcome fuzzy = exitService.exitByCamera("1", CapturedFrame.ofSimulated("1", "ABC-128", 0.91));
        assertThat(fuzzy.outcome()).isEqualTo("AWAITING_PAYMENT");
        assertThat(fuzzy.matchType()).isEqualTo("FUZZY");
        assertThat(fuzzy.session().plate()).isEqualTo("ABC123");
        assertThat(fuzzy.session().feePaisa()).isEqualTo(13000L);
        assertThat(fuzzy.session().barrierOpen()).isFalse();

        // TC-06: >=2 candidates -> AMBIGUOUS (never guess)
        s1.setStatus(SessionStatus.ACTIVE);
        s1.setExitAt(null);
        s1.setFeePaisa(null);
        ParkingSessionEntity s2 = new ParkingSessionEntity(
                1L, "ABC127", "TKT-1-BBB", 4L, null, null, entryAt, null, null, SessionStatus.ACTIVE, null, "SIMULATED", null
        );
        ReflectionTestUtils.setField(s2, "id", 105L);
        when(sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(1L, SessionStatus.ACTIVE)).thenReturn(List.of(s1, s2));

        ExitCameraOutcome ambiguous = exitService.exitByCamera("1", CapturedFrame.ofSimulated("1", "ABC-128", 0.91));
        assertThat(ambiguous.outcome()).isEqualTo("AMBIGUOUS");
        assertThat(ambiguous.session()).isNull();
        assertThat(ambiguous.candidates()).extracting(ExitService.CandidateView::plate)
                .containsExactly("ABC123", "ABC127");

        // TC-07: QR ticket lookup within grace period -> fee 0 -> CLOSED + barrierOpen
        ParkingSessionEntity graceSession = new ParkingSessionEntity(
                1L, null, "TKT-1-QR9", 1L, null, null, NOW.minusSeconds(300), null, null, SessionStatus.ACTIVE, null, "MANUAL", null
        );
        ReflectionTestUtils.setField(graceSession, "id", 109L);
        when(sessions.findByLotIdAndTicketCode(1L, "TKT-1-QR9")).thenReturn(Optional.of(graceSession));
        when(slotService.releaseSlotForExit(1L, 1L, 109L)).thenReturn(freedSlot1);

        ExitManualOutcome qrExit = exitService.exitManual("1", null, "TKT-1-QR9", null);
        assertThat(qrExit.session().feePaisa()).isZero();
        assertThat(qrExit.session().status()).isEqualTo(SessionStatus.CLOSED);
        assertThat(qrExit.session().barrierOpen()).isTrue();
    }

    @Test
    void recognizerTimeoutPropagatesCheckedException_TC08() throws PlateRecognitionException {
        when(plateRecognizer.recognize(any())).thenThrow(new PlateRecognitionException("timeout"));
        assertThatThrownBy(() -> entryService.enter("1", CapturedFrame.ofSimulated("1", "ABC-123", 0.95)))
                .isInstanceOf(PlateRecognitionException.class);
        assertThatThrownBy(() -> exitService.exitByCamera("1", CapturedFrame.ofSimulated("1", "ABC-123", 0.95)))
                .isInstanceOf(PlateRecognitionException.class);
    }
}
