package pk.edu.nust.mcs.parking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import pk.edu.nust.mcs.parking.application.BillingService.PaymentView;
import pk.edu.nust.mcs.parking.application.BillingService.ReceiptView;
import pk.edu.nust.mcs.parking.application.BookingService.BookingView;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.PaymentMethod;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.SimulatedOutcome;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.SlotConflictException;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.payment.SimulatedPaymentGateway;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

class BookingAndBillingServiceMockitoTest {

    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");

    private BookingRepository bookings;
    private SlotRepository slots;
    private ParkingSessionRepository sessions;
    private PaymentRepository payments;
    private ReceiptRepository receipts;
    private VehicleRepository vehicles;
    private ParkingLotRepository lots;
    private TariffRepository tariffs;
    private SlotService slotService;
    private ExplanationService explanationService;
    private EventPublisher eventPublisher;
    private BookingService bookingService;
    private BillingService billingService;

    private ParkingLotEntity lot;
    private SlotEntity slot7;

    @BeforeEach
    void setUp() {
        bookings = mock(BookingRepository.class);
        slots = mock(SlotRepository.class);
        sessions = mock(ParkingSessionRepository.class);
        payments = mock(PaymentRepository.class);
        receipts = mock(ReceiptRepository.class);
        vehicles = mock(VehicleRepository.class);
        lots = mock(ParkingLotRepository.class);
        tariffs = mock(TariffRepository.class);
        slotService = mock(SlotService.class);
        explanationService = mock(ExplanationService.class);
        eventPublisher = mock(EventPublisher.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        PaymentGateway gateway = new SimulatedPaymentGateway();
        bookingService = new BookingService(bookings, slots, sessions, slotService, eventPublisher, clock);
        billingService = new BillingService(
                sessions, payments, receipts, bookings, vehicles, lots, slots, tariffs,
                slotService, explanationService, gateway, eventPublisher, clock
        );

        lot = new ParkingLotEntity("Saddar", "Bank Road", 33.5973, 73.0515, PlateFormat.PAKISTAN, true);
        ReflectionTestUtils.setField(lot, "id", 1L);
        SectionEntity section = new SectionEntity(lot, "S1");
        ReflectionTestUtils.setField(section, "id", 1L);
        slot7 = new SlotEntity(section, 7, 7, SlotStatus.FREE);
        ReflectionTestUtils.setField(slot7, "id", 7L);

        when(slots.findByIdForUpdate(7L)).thenReturn(Optional.of(slot7));
        when(slots.findById(7L)).thenReturn(Optional.of(slot7));
        when(lots.findById(1L)).thenReturn(Optional.of(lot));
        when(bookings.save(any())).thenAnswer(inv -> {
            BookingEntity b = inv.getArgument(0);
            if (b.getId() == null) {
                ReflectionTestUtils.setField(b, "id", 21L);
            }
            return b;
        });
        when(explanationService.recordDecision(anyLong(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    DecisionEventEntity ev = new DecisionEventEntity(
                            inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                            inv.getArgument(3), inv.getArgument(4), "{}", inv.getArgument(6)
                    );
                    ReflectionTestUtils.setField(ev, "id", 90L);
                    return ev;
                });
    }

    @Test
    void adjacentWindowsAllowed_TC14_OverlappingRejected_TC15_AndUnauthorizedCancelRefused_TC18() {
        Instant start = NOW.plusSeconds(3600);
        Instant mid = start.plusSeconds(3600);
        Instant end = mid.plusSeconds(3600);

        when(bookings.existsOverlappingBooking(7L, start, mid)).thenReturn(false);
        when(bookings.existsOverlappingBooking(7L, mid, end)).thenReturn(false);

        BookingView b1 = bookingService.createBooking(1L, 7L, "abc-123", start, mid);
        BookingView b2 = bookingService.createBooking(1L, 7L, "abc-123", mid, end);
        assertThat(b1.plate()).isEqualTo("ABC123");
        assertThat(b2.status()).isEqualTo(BookingStatus.CONFIRMED);

        // TC-15: overlapping 10:59-12:00 -> 409 SlotConflictException
        when(bookings.existsOverlappingBooking(7L, mid.minusSeconds(60), end)).thenReturn(true);
        assertThatThrownBy(() -> bookingService.createBooking(1L, 7L, "ABC123", mid.minusSeconds(60), end))
                .isInstanceOf(SlotConflictException.class);

        // TC-18: driver 2 cannot cancel driver 1's booking
        BookingEntity entity = new BookingEntity(1L, slot7, "ABC123", start, mid, BookingStatus.CONFIRMED, NOW);
        ReflectionTestUtils.setField(entity, "id", 21L);
        when(bookings.findById(21L)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> bookingService.cancelBooking(2L, 21L))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(entity.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void noShowBookingsExpireAfterTwentyMinutesAndReleaseSlot_TC17() {
        slot7.setStatus(SlotStatus.RESERVED);
        BookingEntity overdue = new BookingEntity(
                1L, slot7, "ABC123", NOW.minusSeconds(1200), NOW.plusSeconds(2400),
                BookingStatus.CONFIRMED, NOW.minusSeconds(3600)
        );
        ReflectionTestUtils.setField(overdue, "id", 31L);
        when(bookings.findExpiredConfirmedBookings(NOW.minusSeconds(1200))).thenReturn(List.of(overdue));
        when(sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(1L, SessionStatus.ACTIVE)).thenReturn(List.of());

        int expired = bookingService.expireNoShows();
        assertThat(expired).isEqualTo(1);
        assertThat(overdue.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(slot7.getStatus()).isEqualTo(SlotStatus.FREE);
    }

    @Test
    void paymentDeclinedKeepsBarrierClosed_TC21_AndIdempotencyPreventsDoubleCharge_TC22() {
        UserPrincipal driver = new UserPrincipal(1L, "Driver", "d@test.local", "x", Role.DRIVER, true);
        UserPrincipal otherDriver = new UserPrincipal(2L, "Other", "o@test.local", "x", Role.DRIVER, true);

        ParkingSessionEntity session = new ParkingSessionEntity(
                1L, "ABC123", "TKT-1-AAA", 7L, 7L, 21L,
                NOW.minusSeconds(7200), NOW.minusSeconds(7100), NOW,
                SessionStatus.AWAITING_PAYMENT, 13000L, "SIMULATED", null
        );
        ReflectionTestUtils.setField(session, "id", 101L);

        BookingEntity booking = new BookingEntity(1L, slot7, "ABC123", NOW.minusSeconds(7200), NOW, BookingStatus.CHECKED_IN, NOW);
        ReflectionTestUtils.setField(booking, "id", 21L);

        when(sessions.findById(101L)).thenReturn(Optional.of(session));
        when(bookings.findById(21L)).thenReturn(Optional.of(booking));
        when(tariffs.findFirstByLotIdOrderByIdAsc(1L)).thenReturn(Optional.of(
                new TariffEntity(lot, TariffType.PEAK, 5000, 8000L, null, null, 10)
        ));
        when(slotService.releaseSlotForExit(1L, 7L, 101L)).thenReturn(slot7);
        when(payments.save(any())).thenAnswer(inv -> {
            PaymentEntity p = inv.getArgument(0);
            if (p.getId() == null) {
                ReflectionTestUtils.setField(p, "id", 55L);
            }
            return p;
        });

        // Non-owner driver rejected
        assertThatThrownBy(() -> billingService.processPayment(
                101L, otherDriver, PaymentMethod.CARD_SIM, SimulatedOutcome.APPROVE, "key-unauth"))
                .isInstanceOf(AccessDeniedException.class);

        // TC-21: declined attempt leaves AWAITING_PAYMENT and barrierOpen=false
        when(payments.findByIdempotencyKey("key-decline")).thenReturn(Optional.empty());
        PaymentView declined = billingService.processPayment(
                101L, driver, PaymentMethod.CARD_SIM, SimulatedOutcome.DECLINE, "key-decline"
        );
        assertThat(declined.status()).isEqualTo("DECLINED");
        assertThat(declined.barrierOpen()).isFalse();
        assertThat(declined.receiptNo()).isNull();
        assertThat(session.getStatus()).isEqualTo(SessionStatus.AWAITING_PAYMENT);

        // Approved attempt succeeds
        when(payments.findByIdempotencyKey("key-approve")).thenReturn(Optional.empty());
        PaymentView approved = billingService.processPayment(
                101L, driver, PaymentMethod.CARD_SIM, SimulatedOutcome.APPROVE, "key-approve"
        );
        assertThat(approved.status()).isEqualTo("SUCCEEDED");
        assertThat(approved.barrierOpen()).isTrue();
        assertThat(approved.receiptNo()).isEqualTo("RCP-20261115-000055");
        assertThat(session.getStatus()).isEqualTo(SessionStatus.CLOSED);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.COMPLETED);

        // TC-22: repeating exact same idempotencyKey returns existing payment + receipt without second receipt
        PaymentEntity storedPayment = new PaymentEntity(
                101L, 13000L, "CARD_SIM", "SUCCEEDED", "SIM-GW-123", "key-approve", NOW
        );
        ReflectionTestUtils.setField(storedPayment, "id", 55L);
        ReceiptEntity storedReceipt = new ReceiptEntity(55L, "RCP-20261115-000055", NOW);
        when(payments.findByIdempotencyKey("key-approve")).thenReturn(Optional.of(storedPayment));
        when(receipts.findByPaymentId(55L)).thenReturn(Optional.of(storedReceipt));
        when(receipts.findByReceiptNo("RCP-20261115-000055")).thenReturn(Optional.of(storedReceipt));
        when(payments.findById(55L)).thenReturn(Optional.of(storedPayment));

        PaymentView replayed = billingService.processPayment(
                101L, driver, PaymentMethod.CARD_SIM, SimulatedOutcome.APPROVE, "key-approve"
        );
        assertThat(replayed.paymentId()).isEqualTo(55L);
        assertThat(replayed.receiptNo()).isEqualTo("RCP-20261115-000055");
        verify(receipts, times(1)).save(any());

        // Same key for a different session -> 409 conflict
        ParkingSessionEntity otherSession = new ParkingSessionEntity(
                1L, "XYZ999", "TKT-1-BBB", 7L, null, 21L, NOW, null, null, SessionStatus.AWAITING_PAYMENT, 5000L, "SIM", null
        );
        ReflectionTestUtils.setField(otherSession, "id", 102L);
        when(sessions.findById(102L)).thenReturn(Optional.of(otherSession));
        assertThatThrownBy(() -> billingService.processPayment(
                102L, driver, PaymentMethod.CARD_SIM, SimulatedOutcome.APPROVE, "key-approve"))
                .isInstanceOf(DuplicateResourceException.class);

        // Paying CLOSED session with a new key -> IllegalTransitionException
        when(payments.findByIdempotencyKey("key-new")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> billingService.processPayment(
                101L, driver, PaymentMethod.CARD_SIM, SimulatedOutcome.APPROVE, "key-new"))
                .isInstanceOf(IllegalTransitionException.class);

        // Receipt lookup enforces owner
        ReceiptView receiptView = billingService.getReceipt("RCP-20261115-000055", driver);
        assertThat(receiptView.amountPaisa()).isEqualTo(13000L);
        assertThatThrownBy(() -> billingService.getReceipt("RCP-20261115-000055", otherDriver))
                .isInstanceOf(AccessDeniedException.class);
        verify(receipts, never()).delete(any());
    }
}
