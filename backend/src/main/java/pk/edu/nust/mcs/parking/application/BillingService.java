package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.application.ExplanationService.ExplanationDetails;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.ChangedSlot;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.GateDisplayUpdate;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.GatewayResponse;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.PaymentMethod;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.SimulatedOutcome;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.session.ParkingSession;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

/**
 * Handles idempotent session payments, receipt issuance, and driver session/receipt lookups (F4).
 */
@Service
public class BillingService {

    private static final DateTimeFormatter RECEIPT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final ParkingSessionRepository sessions;
    private final PaymentRepository payments;
    private final ReceiptRepository receipts;
    private final BookingRepository bookings;
    private final VehicleRepository vehicles;
    private final ParkingLotRepository lots;
    private final SlotRepository slots;
    private final TariffRepository tariffs;
    private final SlotService slotService;
    private final ExplanationService explanationService;
    private final PaymentGateway paymentGateway;
    private final EventPublisher eventPublisher;
    private final Clock clock;

    public BillingService(
            ParkingSessionRepository sessions,
            PaymentRepository payments,
            ReceiptRepository receipts,
            BookingRepository bookings,
            VehicleRepository vehicles,
            ParkingLotRepository lots,
            SlotRepository slots,
            TariffRepository tariffs,
            SlotService slotService,
            ExplanationService explanationService,
            PaymentGateway paymentGateway,
            EventPublisher eventPublisher,
            Clock clock) {
        this.sessions = sessions;
        this.payments = payments;
        this.receipts = receipts;
        this.bookings = bookings;
        this.vehicles = vehicles;
        this.lots = lots;
        this.slots = slots;
        this.tariffs = tariffs;
        this.slotService = slotService;
        this.explanationService = explanationService;
        this.paymentGateway = paymentGateway;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    public record PaymentView(
            long paymentId,
            long sessionId,
            long amountPaisa,
            String method,
            String status,
            String gatewayRef,
            String idempotencyKey,
            Instant paidAt,
            SessionStatus sessionStatus,
            boolean barrierOpen,
            String receiptNo,
            String message) {
    }

    public record DriverSessionView(
            long id,
            long lotId,
            String lotName,
            String plate,
            String ticketCode,
            String assignedSlotLabel,
            String actualSlotLabel,
            Instant entryAt,
            Instant parkedAt,
            Instant exitAt,
            SessionStatus status,
            Long feePaisa,
            TariffType tariffType,
            String receiptNo) {
    }

    public record ReceiptView(
            String receiptNo,
            Instant issuedAt,
            long paymentId,
            long sessionId,
            String plate,
            String ticketCode,
            String lotName,
            String slotLabel,
            Instant entryAt,
            Instant exitAt,
            long durationMinutes,
            TariffType tariffType,
            long amountPaisa,
            String method,
            String gatewayRef) {
    }

    /**
     * Processes or idempotently replays payment for an {@code AWAITING_PAYMENT} session (TC-21, TC-22).
     */
    @Transactional
    public PaymentView processPayment(
            long sessionId,
            UserPrincipal caller,
            PaymentMethod method,
            SimulatedOutcome outcome,
            String idempotencyKey) {
        if (caller == null) {
            throw new AccessDeniedException("Authentication required");
        }
        if (method == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("method and idempotencyKey are required");
        }
        String trimmedKey = idempotencyKey.trim();

        ParkingSessionEntity session = sessions.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Session not found: " + sessionId));
        if (caller.getRole() == Role.DRIVER && !isSessionOwnedByDriver(session, caller.getId())) {
            throw new AccessDeniedException("You do not own this parking session");
        }

        Optional<PaymentEntity> existingOpt = payments.findByIdempotencyKey(trimmedKey);
        if (existingOpt.isPresent()) {
            PaymentEntity existing = existingOpt.get();
            if (!existing.getSessionId().equals(sessionId)) {
                throw new DuplicateResourceException("idempotencyKey already bound to another session");
            }
            String receiptNo = receipts.findByPaymentId(existing.getId())
                    .map(ReceiptEntity::getReceiptNo)
                    .orElse(null);
            boolean succeeded = "SUCCEEDED".equals(existing.getStatus());
            return new PaymentView(
                    existing.getId(),
                    existing.getSessionId(),
                    existing.getAmountPaisa(),
                    existing.getMethod(),
                    existing.getStatus(),
                    existing.getGatewayRef(),
                    existing.getIdempotencyKey(),
                    existing.getPaidAt(),
                    session.getStatus(),
                    succeeded && session.getStatus() == SessionStatus.CLOSED,
                    receiptNo,
                    succeeded ? "Payment approved" : "Previous attempt " + existing.getStatus() + "; retry with a new key"
            );
        }

        if (session.getStatus() != SessionStatus.AWAITING_PAYMENT) {
            throw new IllegalTransitionException(session.getStatus(), SessionStatus.CLOSED);
        }

        long amountPaisa = session.getFeePaisa() != null ? session.getFeePaisa() : 0L;
        GatewayResponse gw = paymentGateway.charge(
                sessionId, Money.ofPaisa(amountPaisa), method, outcome, trimmedKey
        );

        if (!"SUCCEEDED".equals(gw.status())) {
            PaymentEntity failed = payments.save(new PaymentEntity(
                    sessionId,
                    amountPaisa,
                    method.name(),
                    gw.status(),
                    gw.gatewayRef(),
                    trimmedKey,
                    null
            ));
            return new PaymentView(
                    failed.getId(),
                    sessionId,
                    amountPaisa,
                    failed.getMethod(),
                    failed.getStatus(),
                    failed.getGatewayRef(),
                    failed.getIdempotencyKey(),
                    null,
                    session.getStatus(),
                    false,
                    null,
                    gw.message()
            );
        }

        Instant now = clock.instant();
        PaymentEntity succeeded = payments.save(new PaymentEntity(
                sessionId,
                amountPaisa,
                method.name(),
                "SUCCEEDED",
                gw.gatewayRef(),
                trimmedKey,
                now
        ));

        String receiptNo = "RCP-%s-%06d".formatted(RECEIPT_DATE.format(now), succeeded.getId());
        receipts.save(new ReceiptEntity(succeeded.getId(), receiptNo, now));

        ParkingSession domain = PersistenceMapper.toDomain(session);
        domain.transitionTo(SessionStatus.CLOSED);
        PersistenceMapper.applyDomain(domain, session);
        sessions.save(session);

        if (session.getBookingId() != null) {
            bookings.findById(session.getBookingId()).ifPresent(booking -> {
                if (booking.getStatus() == BookingStatus.CHECKED_IN) {
                    booking.setStatus(BookingStatus.COMPLETED);
                    bookings.save(booking);
                }
            });
        }

        long slotToFreeId = session.getActualSlotId() != null
                ? session.getActualSlotId()
                : session.getAssignedSlotId();
        SlotEntity freedSlot = slotService.releaseSlotForExit(session.getLotId(), slotToFreeId, session.getId());

        DecisionEventEntity event = explanationService.recordDecision(
                session.getLotId(),
                sessionId,
                "PAYMENT_SUCCEEDED",
                "Payment " + Money.ofPaisa(amountPaisa) + " approved via " + method
                        + "; receipt " + receiptNo + " issued.",
                "BillingService.IdempotentPayment + SessionStatus(AWAITING_PAYMENT -> CLOSED)",
                ExplanationDetails.empty(),
                now
        );

        eventPublisher.publish(new ParkingEvent.VehicleExited(
                session.getLotId(), sessionId, domain.plate(), Money.ofPaisa(amountPaisa), now
        ));
        slotService.publishLotSlotUpdate(session.getLotId(), now, List.of(
                new ChangedSlot(freedSlot.getId(), freedSlot.label(), freedSlot.getStatus(), null, null)
        ));
        eventPublisher.publishGateDisplay(new GateDisplayUpdate(
                String.valueOf(session.getLotId()),
                session.getLotId(),
                "EXIT_OPEN",
                freedSlot.displayLabel(),
                freedSlot.getSection().getCode(),
                freedSlot.getNumber(),
                EntryService.maskPlate(session.getPlate()),
                session.getTicketCode(),
                amountPaisa,
                "Payment approved! Barrier open",
                now,
                event.getId()
        ));

        return new PaymentView(
                succeeded.getId(),
                sessionId,
                amountPaisa,
                succeeded.getMethod(),
                succeeded.getStatus(),
                succeeded.getGatewayRef(),
                succeeded.getIdempotencyKey(),
                succeeded.getPaidAt(),
                SessionStatus.CLOSED,
                true,
                receiptNo,
                gw.message()
        );
    }

    @Transactional(readOnly = true)
    public List<DriverSessionView> getMySessions(long driverUserId) {
        List<BookingEntity> myBookings = bookings.findByUserIdWithSlotOrderByStartAtDesc(driverUserId);
        List<VehicleEntity> myVehicles = vehicles.findByUserId(driverUserId);

        Set<Long> bookingIds = new LinkedHashSet<>();
        Set<String> plates = new LinkedHashSet<>();
        for (BookingEntity b : myBookings) {
            bookingIds.add(b.getId());
            if (b.getPlate() != null) {
                plates.add(b.getPlate());
            }
        }
        for (VehicleEntity v : myVehicles) {
            if (v.getPlate() != null) {
                plates.add(v.getPlate());
            }
        }

        List<ParkingSessionEntity> matched;
        if (!bookingIds.isEmpty() && !plates.isEmpty()) {
            matched = sessions.findByBookingIdInOrPlateInOrderByEntryAtDescIdDesc(bookingIds, plates);
        } else if (!bookingIds.isEmpty()) {
            matched = sessions.findByBookingIdInOrderByEntryAtDescIdDesc(bookingIds);
        } else if (!plates.isEmpty()) {
            matched = sessions.findByPlateInOrderByEntryAtDescIdDesc(plates);
        } else {
            return List.of();
        }

        Map<Long, String> lotNames = lots.findAll().stream()
                .collect(Collectors.toMap(ParkingLotEntity::getId, ParkingLotEntity::getName));
        Map<Long, TariffType> tariffByLot = new HashMap<>();
        for (TariffEntity t : tariffs.findByLotIdIn(lotNames.keySet())) {
            tariffByLot.putIfAbsent(t.getLot().getId(), t.getType());
        }

        List<Long> sessionIds = matched.stream().map(ParkingSessionEntity::getId).toList();
        Map<Long, PaymentEntity> paymentBySession = new HashMap<>();
        for (PaymentEntity p : payments.findBySessionIdInAndStatus(sessionIds, "SUCCEEDED")) {
            paymentBySession.putIfAbsent(p.getSessionId(), p);
        }
        List<Long> paymentIds = paymentBySession.values().stream().map(PaymentEntity::getId).toList();
        Map<Long, String> receiptByPayment = new HashMap<>();
        if (!paymentIds.isEmpty()) {
            for (ReceiptEntity r : receipts.findByPaymentIdIn(paymentIds)) {
                receiptByPayment.put(r.getPaymentId(), r.getReceiptNo());
            }
        }

        return matched.stream().map(s -> {
            String assignedLabel = slotLabel(s.getAssignedSlotId());
            String actualLabel = s.getActualSlotId() != null ? slotLabel(s.getActualSlotId()) : null;
            PaymentEntity pay = paymentBySession.get(s.getId());
            String receiptNo = pay != null ? receiptByPayment.get(pay.getId()) : null;
            return new DriverSessionView(
                    s.getId(),
                    s.getLotId(),
                    lotNames.getOrDefault(s.getLotId(), "Lot " + s.getLotId()),
                    s.getPlate(),
                    s.getTicketCode(),
                    assignedLabel,
                    actualLabel,
                    s.getEntryAt(),
                    s.getParkedAt(),
                    s.getExitAt(),
                    s.getStatus(),
                    s.getFeePaisa(),
                    tariffByLot.get(s.getLotId()),
                    receiptNo
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public ReceiptView getReceipt(String receiptNo, UserPrincipal caller) {
        if (caller == null) {
            throw new AccessDeniedException("Authentication required");
        }
        ReceiptEntity receipt = receipts.findByReceiptNo(receiptNo)
                .orElseThrow(() -> new ResourceNotFoundException("Receipt not found: " + receiptNo));
        PaymentEntity payment = payments.findById(receipt.getPaymentId())
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found for receipt: " + receiptNo));
        ParkingSessionEntity session = sessions.findById(payment.getSessionId())
                .orElseThrow(() -> new ResourceNotFoundException("Session not found for receipt: " + receiptNo));
        if (caller.getRole() == Role.DRIVER && !isSessionOwnedByDriver(session, caller.getId())) {
            throw new AccessDeniedException("You do not own this receipt");
        }

        String lotName = lots.findById(session.getLotId())
                .map(ParkingLotEntity::getName)
                .orElse("Lot " + session.getLotId());
        TariffType tariffType = tariffs.findFirstByLotIdOrderByIdAsc(session.getLotId())
                .map(TariffEntity::getType)
                .orElse(TariffType.HOURLY);
        long slotId = session.getActualSlotId() != null ? session.getActualSlotId() : session.getAssignedSlotId();
        String slotLabel = slotLabel(slotId);
        Instant exitAt = session.getExitAt() != null ? session.getExitAt() : receipt.getIssuedAt();
        long durationMinutes = Duration.between(session.getEntryAt(), exitAt).toMinutes();

        return new ReceiptView(
                receipt.getReceiptNo(),
                receipt.getIssuedAt(),
                payment.getId(),
                session.getId(),
                session.getPlate(),
                session.getTicketCode(),
                lotName,
                slotLabel,
                session.getEntryAt(),
                exitAt,
                durationMinutes,
                tariffType,
                payment.getAmountPaisa(),
                payment.getMethod(),
                payment.getGatewayRef()
        );
    }

    private boolean isSessionOwnedByDriver(ParkingSessionEntity session, long driverUserId) {
        if (session.getBookingId() != null) {
            Optional<BookingEntity> booking = bookings.findById(session.getBookingId());
            if (booking.isPresent() && booking.get().getUserId().equals(driverUserId)) {
                return true;
            }
        }
        if (session.getPlate() != null) {
            boolean ownsBookedPlate = bookings.findByUserIdWithSlotOrderByStartAtDesc(driverUserId).stream()
                    .anyMatch(b -> session.getPlate().equals(b.getPlate()));
            if (ownsBookedPlate) {
                return true;
            }
            return vehicles.findByUserId(driverUserId).stream()
                    .anyMatch(v -> session.getPlate().equals(v.getPlate()));
        }
        return false;
    }

    private String slotLabel(long slotId) {
        return slots.findById(slotId)
                .map(SlotEntity::label)
                .orElse("Slot-" + slotId);
    }
}
