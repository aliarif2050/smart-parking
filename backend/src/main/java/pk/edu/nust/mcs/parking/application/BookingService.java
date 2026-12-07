package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.ChangedSlot;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.booking.TimeWindow;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.error.SlotConflictException;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;

/**
 * Manages advance slot reservations (F3), enforcing half-open {@link TimeWindow} rules under
 * pessimistic slot locks, driver ownership checks, and 20-minute no-show expiration.
 */
@Service
public class BookingService {

    public static final Duration NO_SHOW_GRACE = Duration.ofMinutes(20);

    private final BookingRepository bookings;
    private final SlotRepository slots;
    private final ParkingSessionRepository sessions;
    private final SlotService slotService;
    private final EventPublisher eventPublisher;
    private final Clock clock;

    public BookingService(
            BookingRepository bookings,
            SlotRepository slots,
            ParkingSessionRepository sessions,
            SlotService slotService,
            EventPublisher eventPublisher,
            Clock clock) {
        this.bookings = bookings;
        this.slots = slots;
        this.sessions = sessions;
        this.slotService = slotService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    public record BookingView(
            long id,
            long userId,
            long lotId,
            String lotName,
            long slotId,
            String slotLabel,
            String plate,
            Instant startAt,
            Instant endAt,
            BookingStatus status,
            Instant createdAt) {
    }

    /**
     * Reserves a specific slot for {@code [startAt, endAt)} under a {@code PESSIMISTIC_WRITE} lock.
     */
    // SC:CONCURRENCY - slot row lock prevents concurrent overlapping bookings on the same slot
    @Transactional
    public BookingView createBooking(long userId, long slotId, String rawPlate, Instant startAt, Instant endAt) {
        PlateNumber plate = PlateNumber.of(rawPlate);
        TimeWindow window = TimeWindow.bookable(startAt, endAt, clock);

        SlotEntity slot = slots.findByIdForUpdate(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));
        ParkingLotEntity lot = slot.getSection().getLot();
        if (!lot.getPlateFormat().accepts(plate)) {
            throw new IllegalArgumentException(
                    "Plate " + plate.value() + " is invalid for lot format " + lot.getPlateFormat());
        }
        if (slot.getStatus() == SlotStatus.OUT_OF_SERVICE) {
            throw new SlotConflictException("Slot " + slot.label() + " is out of service");
        }
        if (bookings.existsOverlappingBooking(slotId, window.start(), window.end())) {
            throw new SlotConflictException(
                    "Slot " + slot.label() + " already has an overlapping booking in that window");
        }

        Instant now = clock.instant();
        BookingEntity saved = bookings.save(new BookingEntity(
                userId,
                slot,
                plate.value(),
                window.start(),
                window.end(),
                BookingStatus.CONFIRMED,
                now
        ));
        eventPublisher.publish(new ParkingEvent.BookingConfirmed(
                lot.getId(), saved.getId(), slot.getId(), plate, window, now
        ));
        return toView(saved);
    }

    @Transactional(readOnly = true)
    public List<BookingView> getMyBookings(long userId) {
        return bookings.findByUserIdWithSlotOrderByStartAtDesc(userId).stream()
                .map(BookingService::toView)
                .toList();
    }

    /**
     * Cancels a {@code CONFIRMED} booking owned by {@code userId}.
     */
    @Transactional
    public void cancelBooking(long userId, long bookingId) {
        BookingEntity booking = bookings.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + bookingId));
        if (!booking.getUserId().equals(userId)) {
            throw new AccessDeniedException("Cannot cancel another driver's booking");
        }
        if (!booking.getStatus().canMoveTo(BookingStatus.CANCELLED)) {
            throw new IllegalTransitionException(
                    "Cannot cancel booking in status " + booking.getStatus());
        }
        booking.setStatus(BookingStatus.CANCELLED);
        bookings.save(booking);
        releaseSlotIfReservedWithoutSession(booking.getSlot().getId());
    }

    /**
     * Expires confirmed bookings whose start time is at least 20 minutes in the past (TC-17).
     */
    @Scheduled(fixedDelayString = "${parking.booking.expiry-check-ms:60000}")
    @Transactional
    public int expireNoShows() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(NO_SHOW_GRACE);
        List<BookingEntity> expired = bookings.findExpiredConfirmedBookings(cutoff);
        int count = 0;
        for (BookingEntity booking : expired) {
            if (!booking.getStatus().canMoveTo(BookingStatus.EXPIRED)) {
                continue;
            }
            booking.setStatus(BookingStatus.EXPIRED);
            bookings.save(booking);
            releaseSlotIfReservedWithoutSession(booking.getSlot().getId());
            count++;
        }
        return count;
    }

    private void releaseSlotIfReservedWithoutSession(long slotId) {
        SlotEntity slot = slots.findByIdForUpdate(slotId).orElse(null);
        if (slot == null || slot.getStatus() != SlotStatus.RESERVED) {
            return;
        }
        long lotId = slot.getSection().getLot().getId();
        boolean heldByActiveSession = sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lotId, SessionStatus.ACTIVE)
                .stream()
                .anyMatch(s -> s.getAssignedSlotId().equals(slotId)
                        || (s.getActualSlotId() != null && s.getActualSlotId().equals(slotId)));
        if (!heldByActiveSession) {
            slot.setStatus(SlotStatus.FREE);
            slots.save(slot);
            slotService.publishLotSlotUpdate(lotId, clock.instant(), List.of(
                    new ChangedSlot(slot.getId(), slot.label(), SlotStatus.FREE, null, null)
            ));
        }
    }

    private static BookingView toView(BookingEntity b) {
        SlotEntity slot = b.getSlot();
        ParkingLotEntity lot = slot.getSection().getLot();
        return new BookingView(
                b.getId(),
                b.getUserId(),
                lot.getId(),
                lot.getName(),
                slot.getId(),
                slot.label(),
                b.getPlate(),
                b.getStartAt(),
                b.getEndAt(),
                b.getStatus(),
                b.getCreatedAt()
        );
    }
}
