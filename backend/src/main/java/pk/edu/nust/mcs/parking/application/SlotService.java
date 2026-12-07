package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pk.edu.nust.mcs.parking.application.ExplanationService.ExplanationDetails;
import pk.edu.nust.mcs.parking.application.ExplanationService.ReidCandidateView;
import pk.edu.nust.mcs.parking.application.ExplanationService.ReidDecisionView;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.ChangedSlot;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.SlotTopicUpdate;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.LotFullException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.error.SlotConflictException;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.domain.occupancy.OccupancyDebouncer;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.WaitingSession;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.ParkingSession;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.NearestSlotAllocator;
import pk.edu.nust.mcs.parking.domain.slot.SlotCandidate;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;

/**
 * Manages pessimistic-lock slot allocation, debounced overhead slot observations,
 * wrong-slot re-ID resolution, and manual guard relocation.
 */
@Service
public class SlotService {

    private final SlotRepository slots;
    private final BookingRepository bookings;
    private final ParkingSessionRepository sessions;
    private final VehicleFingerprintRepository fingerprints;
    private final AlertService alertService;
    private final ExplanationService explanationService;
    private final EventPublisher eventPublisher;
    private final Clock clock;
    private final Duration bookingBuffer;
    private final double minReidScore;
    private final double minReidMargin;
    private final ConcurrentMap<Long, OccupancyDebouncer> debouncers = new ConcurrentHashMap<>();

    public SlotService(
            SlotRepository slots,
            BookingRepository bookings,
            ParkingSessionRepository sessions,
            VehicleFingerprintRepository fingerprints,
            AlertService alertService,
            ExplanationService explanationService,
            EventPublisher eventPublisher,
            Clock clock,
            @Value("${parking.slot.booking-buffer-hours:2}") long bookingBufferHours,
            @Value("${parking.reid.min-score:0.70}") double minReidScore,
            @Value("${parking.reid.min-margin:0.10}") double minReidMargin) {
        this.slots = slots;
        this.bookings = bookings;
        this.sessions = sessions;
        this.fingerprints = fingerprints;
        this.alertService = alertService;
        this.explanationService = explanationService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.bookingBuffer = Duration.ofHours(bookingBufferHours);
        this.minReidScore = minReidScore;
        this.minReidMargin = minReidMargin;
    }

    public record AllocatedSlot(SlotEntity slot, Long bookingId, boolean fromBooking) {
    }

    public record ObservationOutcome(
            long slotId,
            String label,
            boolean rawOccupied,
            SlotStatus debouncedStatus,
            boolean stateChanged,
            String resolution,
            Long sessionId,
            Long alertId,
            Long eventId) {
    }

    public record RelocateOutcome(
            long sessionId,
            String plate,
            long previousAssignedSlotId,
            long actualSlotId,
            String actualSlotLabel,
            Instant parkedAt,
            SessionStatus status,
            long eventId) {
    }

    /**
     * Allocates either a matching {@code CONFIRMED} booked slot in window or the lowest
     * {@code distance_rank} {@code FREE} slot under a {@code PESSIMISTIC_WRITE} lock.
     */
    // SC:CONCURRENCY - serialized by database PESSIMISTIC_WRITE lock to prevent double allocation (TC-10)
    @Transactional
    public AllocatedSlot allocateNearestSlot(long lotId, PlateNumber plateOrNull, Instant arrivalTime) {
        Instant now = arrivalTime != null ? arrivalTime : clock.instant();

        if (plateOrNull != null) {
            List<BookingEntity> matching = bookings.findMatchingConfirmedInWindow(lotId, plateOrNull.value(), now);
            if (!matching.isEmpty()) {
                BookingEntity booking = matching.getFirst();
                SlotEntity bookedSlot = slots.findByIdForUpdate(booking.getSlot().getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Booked slot not found"));
                if (bookedSlot.getStatus() == SlotStatus.FREE) {
                    bookedSlot.setStatus(SlotStatus.RESERVED);
                    bookedSlot = slots.saveAndFlush(bookedSlot);
                    booking.setStatus(BookingStatus.CHECKED_IN);
                    bookings.save(booking);
                    resetDebouncerAfterCommit(bookedSlot.getId());
                    return new AllocatedSlot(bookedSlot, booking.getId(), true);
                }
            }
        }

        List<SlotEntity> freeSlots = slots.findByLotIdAndStatusForUpdate(lotId, SlotStatus.FREE).stream()
                .filter(s -> s.getStatus() == SlotStatus.FREE)
                .toList();
        if (freeSlots.isEmpty()) {
            throw new LotFullException(lotId);
        }

        List<Long> freeSlotIds = freeSlots.stream().map(SlotEntity::getId).toList();
        Map<Long, Instant> earliestBookingBySlot = new HashMap<>();
        for (BookingEntity b : bookings.findActiveConfirmedBookingsForSlots(freeSlotIds, now)) {
            earliestBookingBySlot.merge(
                    b.getSlot().getId(),
                    b.getStartAt(),
                    (a, c) -> a.isBefore(c) ? a : c
            );
        }

        List<SlotCandidate> candidates = freeSlots.stream()
                .map(s -> PersistenceMapper.toCandidate(s, earliestBookingBySlot.get(s.getId())))
                .toList();

        NearestSlotAllocator allocator = new NearestSlotAllocator(Clock.fixed(now, ZoneOffset.UTC), bookingBuffer);
        SlotCandidate selected = allocator.select(candidates)
                .orElseThrow(() -> new LotFullException(lotId));

        SlotEntity chosen = freeSlots.stream()
                .filter(s -> s.getId().equals(selected.slotId()))
                .findFirst()
                .orElseThrow(() -> new LotFullException(lotId));

        chosen.setStatus(SlotStatus.RESERVED);
        chosen = slots.saveAndFlush(chosen);
        resetDebouncerAfterCommit(chosen.getId());
        return new AllocatedSlot(chosen, null, false);
    }

    /**
     * Records one overhead occupancy observation, filters flicker with {@link OccupancyDebouncer},
     * and resolves wrong-slot parking via {@link RelocationResolver}.
     */
    @Transactional
    public ObservationOutcome recordObservation(
            long slotId,
            boolean occupied,
            double coverage,
            Instant observedAt,
            float[] embedding,
            String source) {
        if (!(coverage >= 0.0 && coverage <= 1.0)) {
            throw new IllegalArgumentException("coverage must be in [0.0, 1.0]");
        }
        VehicleFingerprint observedFp = (embedding != null && embedding.length > 0)
                ? new VehicleFingerprint(embedding)
                : null;
        Instant effectiveTime = observedAt != null ? observedAt : clock.instant();

        SlotEntity slot = slots.findByIdForUpdate(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));
        long lotId = slot.getSection().getLot().getId();
        boolean currentlyOccupied = slot.getStatus() == SlotStatus.OCCUPIED;

        OccupancyDebouncer debouncer = debouncers.computeIfAbsent(
                slotId,
                id -> new OccupancyDebouncer(currentlyOccupied, OccupancyDebouncer.DEFAULT_THRESHOLD)
        );
        Optional<Boolean> confirmed = debouncer.observe(slotId, occupied);
        if (confirmed.isEmpty()) {
            return new ObservationOutcome(
                    slotId,
                    slot.label(),
                    occupied,
                    slot.getStatus(),
                    false,
                    "NONE",
                    null,
                    null,
                    null
            );
        }

        boolean newOccupied = confirmed.get();
        if (!newOccupied) {
            if (slot.getStatus() != SlotStatus.OUT_OF_SERVICE) {
                slot.setStatus(SlotStatus.FREE);
                slot = slots.save(slot);
            }
            DecisionEventEntity event = explanationService.recordDecision(
                    lotId,
                    null,
                    "SLOT_VACATED",
                    "Slot " + slot.label() + " confirmed FREE after 3 unoccupied observations.",
                    "OccupancyDebouncer(threshold=3)",
                    ExplanationDetails.empty(),
                    effectiveTime
            );
            eventPublisher.publish(new ParkingEvent.SlotChanged(lotId, slotId, slot.getStatus(), null, effectiveTime));
            publishLotSlotUpdate(lotId, effectiveTime, List.of(
                    new ChangedSlot(slotId, slot.label(), slot.getStatus(), null, null)
            ));
            return new ObservationOutcome(
                    slotId,
                    slot.label(),
                    false,
                    slot.getStatus(),
                    true,
                    "VACATED",
                    null,
                    null,
                    event.getId()
            );
        }

        return handleConfirmedOccupied(slot, lotId, occupied, effectiveTime, observedFp);
    }

    private ObservationOutcome handleConfirmedOccupied(
            SlotEntity slot,
            long lotId,
            boolean rawOccupied,
            Instant effectiveTime,
            VehicleFingerprint observedFp) {
        List<ParkingSessionEntity> waitingEntities =
                sessions.findByLotIdAndStatusAndParkedAtIsNullOrderByEntryAtAscIdAsc(lotId, SessionStatus.ACTIVE);
        Map<Long, VehicleFingerprint> storedFps = loadFingerprints(waitingEntities);

        List<WaitingSession> waiting = waitingEntities.stream()
                .map(s -> new WaitingSession(s.getId(), s.getAssignedSlotId(), storedFps.get(s.getId())))
                .toList();

        RelocationResolver resolver = new RelocationResolver(minReidScore, minReidMargin);
        RelocationResolver.Resolution resolution = resolver.resolve(slot.getId(), observedFp, waiting);
        List<ReidCandidateView> candidateScores = scoreCandidates(observedFp, waitingEntities, storedFps);

        // SC:SEALED - exhaustive handling over RelocationResolver.Resolution sealed subtypes
        return switch (resolution) {
            case RelocationResolver.ConfirmedAssigned confirmed -> {
                ParkingSessionEntity session = findInList(waitingEntities, confirmed.sessionId());
                ParkingSession domain = PersistenceMapper.toDomain(session);
                domain.markParked(slot.getId(), ensureNotBeforeEntry(effectiveTime, domain.entryAt()));
                PersistenceMapper.applyDomain(domain, session);
                sessions.save(session);

                slot.setStatus(SlotStatus.OCCUPIED);
                slots.save(slot);

                DecisionEventEntity event = explanationService.recordDecision(
                        lotId,
                        session.getId(),
                        "SLOT_CONFIRMED",
                        "Vehicle " + displayPlate(session) + " confirmed parked in assigned slot " + slot.label() + ".",
                        "OccupancyDebouncer(threshold=3) + AssignedSlotMatch",
                        ExplanationDetails.empty(),
                        effectiveTime
                );
                eventPublisher.publish(new ParkingEvent.SlotChanged(
                        lotId, slot.getId(), SlotStatus.OCCUPIED, session.getId(), effectiveTime
                ));
                publishLotSlotUpdate(lotId, effectiveTime, List.of(
                        new ChangedSlot(slot.getId(), slot.label(), SlotStatus.OCCUPIED, session.getId(), session.getPlate())
                ));
                yield new ObservationOutcome(
                        slot.getId(), slot.label(), rawOccupied, SlotStatus.OCCUPIED,
                        true, "CONFIRMED_ASSIGNED", session.getId(), null, event.getId()
                );
            }
            case RelocationResolver.AutoRemappedSingle remapped -> applyAutoRemap(
                    slot, lotId, rawOccupied, effectiveTime, waitingEntities,
                    remapped.sessionId(), remapped.previousSlotId(), null,
                    "RelocationResolver(singleWaitingSession)",
                    new ReidDecisionView("SINGLE_WAITING_AUTO", remapped.sessionId(), null, candidateScores)
            );
            case RelocationResolver.AutoRemappedByReId remapped -> applyAutoRemap(
                    slot, lotId, rawOccupied, effectiveTime, waitingEntities,
                    remapped.sessionId(), remapped.previousSlotId(), remapped.score(),
                    "VehicleMatcher.Cosine(minScore=" + formatDouble(minReidScore)
                            + ", minMargin=" + formatDouble(minReidMargin) + ")",
                    new ReidDecisionView("MATCH", remapped.sessionId(), remapped.score(), candidateScores)
            );
            case RelocationResolver.AskGuard askGuard -> {
                slot.setStatus(SlotStatus.OCCUPIED);
                slots.save(slot);

                Double topScore = candidateScores.isEmpty() ? null : candidateScores.getFirst().cosineScore();
                DecisionEventEntity event = explanationService.recordDecision(
                        lotId,
                        null,
                        "WRONG_SLOT_GUARD_REQUIRED",
                        "Ambiguous wrong-slot occupancy at " + slot.label() + ": " + askGuard.reason()
                                + " (candidates=" + askGuard.candidateSessionIds() + ").",
                        "VehicleMatcher.Cosine(minScore=" + formatDouble(minReidScore)
                                + ", minMargin=" + formatDouble(minReidMargin) + ")",
                        new ExplanationDetails(
                                List.of(),
                                null,
                                null,
                                new ReidDecisionView("ASK_GUARD", null, topScore, candidateScores)
                        ),
                        effectiveTime
                );
                AlertService.AlertView alert = alertService.raiseIfAbsent(
                        lotId,
                        AlertType.WRONG_SLOT,
                        AlertType.WRONG_SLOT.defaultSeverity(),
                        "Guard decision required for " + slot.label() + ": " + askGuard.reason(),
                        null,
                        event.getId()
                );
                eventPublisher.publish(new ParkingEvent.SlotChanged(
                        lotId, slot.getId(), SlotStatus.OCCUPIED, null, effectiveTime
                ));
                publishLotSlotUpdate(lotId, effectiveTime, List.of(
                        new ChangedSlot(slot.getId(), slot.label(), SlotStatus.OCCUPIED, null, null)
                ));
                yield new ObservationOutcome(
                        slot.getId(), slot.label(), rawOccupied, SlotStatus.OCCUPIED,
                        true, "GUARD_DECISION_REQUIRED", null, alert.id(), event.getId()
                );
            }
            case RelocationResolver.UnknownVehicle unknown -> {
                slot.setStatus(SlotStatus.OCCUPIED);
                slots.save(slot);

                DecisionEventEntity event = explanationService.recordDecision(
                        lotId,
                        null,
                        "UNKNOWN_VEHICLE",
                        "Unassigned vehicle occupied " + slot.label() + " with zero unparked sessions in lot.",
                        "RelocationResolver(waiting=0 -> UNKNOWN_VEHICLE)",
                        ExplanationDetails.empty(),
                        effectiveTime
                );
                AlertService.AlertView alert = alertService.raiseIfAbsent(
                        lotId,
                        AlertType.UNKNOWN_VEHICLE,
                        AlertType.UNKNOWN_VEHICLE.defaultSeverity(),
                        "Unknown vehicle detected in " + slot.label() + " with no awaiting entry session",
                        null,
                        event.getId()
                );
                eventPublisher.publish(new ParkingEvent.SlotChanged(
                        lotId, slot.getId(), SlotStatus.OCCUPIED, null, effectiveTime
                ));
                publishLotSlotUpdate(lotId, effectiveTime, List.of(
                        new ChangedSlot(slot.getId(), slot.label(), SlotStatus.OCCUPIED, null, null)
                ));
                yield new ObservationOutcome(
                        slot.getId(), slot.label(), rawOccupied, SlotStatus.OCCUPIED,
                        true, "UNKNOWN_VEHICLE", null, alert.id(), event.getId()
                );
            }
        };
    }

    private ObservationOutcome applyAutoRemap(
            SlotEntity observedSlot,
            long lotId,
            boolean rawOccupied,
            Instant effectiveTime,
            List<ParkingSessionEntity> waitingEntities,
            long sessionId,
            long previousSlotId,
            Double similarityScore,
            String ruleApplied,
            ReidDecisionView reidView) {
        ParkingSessionEntity session = findInList(waitingEntities, sessionId);
        ParkingSession domain = PersistenceMapper.toDomain(session);
        domain.relocateTo(observedSlot.getId(), ensureNotBeforeEntry(effectiveTime, domain.entryAt()));
        PersistenceMapper.applyDomain(domain, session);
        sessions.save(session);

        List<ChangedSlot> changedSlots = new ArrayList<>();
        SlotEntity previousSlot = slots.findByIdForUpdate(previousSlotId).orElse(null);
        String prevLabel = previousSlot != null ? previousSlot.label() : ("Slot#" + previousSlotId);
        if (previousSlot != null && previousSlot.getStatus() == SlotStatus.RESERVED
                && !sessions.existsByLotIdAndAssignedSlotIdAndStatusAndParkedAtIsNullAndIdNot(
                        lotId, previousSlotId, SessionStatus.ACTIVE, sessionId)) {
            previousSlot.setStatus(SlotStatus.FREE);
            slots.save(previousSlot);
            resetDebouncerAfterCommit(previousSlotId);
            changedSlots.add(new ChangedSlot(previousSlotId, prevLabel, SlotStatus.FREE, null, null));
        }

        observedSlot.setStatus(SlotStatus.OCCUPIED);
        slots.save(observedSlot);
        changedSlots.add(new ChangedSlot(
                observedSlot.getId(), observedSlot.label(), SlotStatus.OCCUPIED, sessionId, session.getPlate()
        ));

        String scoreText = similarityScore != null ? " (re-ID cosine %.2f)".formatted(similarityScore) : "";
        String summary = "WRONG SLOT: %s parked in %s instead of %s%s; session remapped."
                .formatted(displayPlate(session), observedSlot.label(), prevLabel, scoreText);
        DecisionEventEntity event = explanationService.recordDecision(
                lotId,
                sessionId,
                "WRONG_SLOT_REMAPPED",
                summary,
                ruleApplied,
                new ExplanationDetails(List.of(), null, null, reidView),
                effectiveTime
        );
        AlertService.AlertView alert = alertService.raiseIfAbsent(
                lotId,
                AlertType.WRONG_SLOT,
                AlertType.WRONG_SLOT.defaultSeverity(),
                summary,
                sessionId,
                event.getId()
        );
        eventPublisher.publish(new ParkingEvent.WrongSlotRemapped(
                lotId,
                sessionId,
                previousSlotId,
                observedSlot.getId(),
                similarityScore != null ? similarityScore : 1.0,
                effectiveTime
        ));
        publishLotSlotUpdate(lotId, effectiveTime, changedSlots);
        return new ObservationOutcome(
                observedSlot.getId(),
                observedSlot.label(),
                rawOccupied,
                SlotStatus.OCCUPIED,
                true,
                "REMAPPED_WRONG_SLOT",
                sessionId,
                alert.id(),
                event.getId()
        );
    }

    /**
     * Manually relocates an active session to {@code actualSlotId} upon guard confirmation.
     */
    @Transactional
    public RelocateOutcome relocateSession(long sessionId, long actualSlotId, String reason) {
        ParkingSessionEntity session = sessions.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Session not found: " + sessionId));
        if (session.getStatus() != SessionStatus.ACTIVE) {
            throw new IllegalTransitionException("Cannot relocate session in status " + session.getStatus());
        }

        SlotEntity targetSlot = slots.findByIdForUpdate(actualSlotId)
                .orElseThrow(() -> new ResourceNotFoundException("Target slot not found: " + actualSlotId));
        long lotId = session.getLotId();
        if (!targetSlot.getSection().getLot().getId().equals(lotId)) {
            throw new SlotConflictException("Target slot does not belong to session lot " + lotId);
        }
        if (targetSlot.getStatus() == SlotStatus.OUT_OF_SERVICE) {
            throw new SlotConflictException("Target slot " + targetSlot.label() + " is OUT_OF_SERVICE");
        }
        if (sessions.existsByLotIdAndActualSlotIdAndStatusAndIdNot(lotId, actualSlotId, SessionStatus.ACTIVE, sessionId)) {
            throw new SlotConflictException("Target slot " + targetSlot.label() + " is already occupied by another session");
        }
        if (targetSlot.getStatus() == SlotStatus.RESERVED
                && !targetSlot.getId().equals(session.getAssignedSlotId())
                && sessions.existsByLotIdAndAssignedSlotIdAndStatusAndParkedAtIsNullAndIdNot(
                        lotId, actualSlotId, SessionStatus.ACTIVE, sessionId)) {
            throw new SlotConflictException("Target slot " + targetSlot.label() + " is reserved for another entering session");
        }

        long previousEffectiveSlotId = session.getActualSlotId() != null
                ? session.getActualSlotId()
                : session.getAssignedSlotId();
        List<ChangedSlot> changedSlots = new ArrayList<>();
        if (previousEffectiveSlotId != actualSlotId) {
            SlotEntity prevSlot = slots.findByIdForUpdate(previousEffectiveSlotId).orElse(null);
            if (prevSlot != null && prevSlot.getStatus() != SlotStatus.OUT_OF_SERVICE
                    && !sessions.existsByLotIdAndActualSlotIdAndStatusAndIdNot(
                            lotId, previousEffectiveSlotId, SessionStatus.ACTIVE, sessionId)) {
                prevSlot.setStatus(SlotStatus.FREE);
                slots.save(prevSlot);
                resetDebouncerAfterCommit(previousEffectiveSlotId);
                changedSlots.add(new ChangedSlot(previousEffectiveSlotId, prevSlot.label(), SlotStatus.FREE, null, null));
            }
        }

        targetSlot.setStatus(SlotStatus.OCCUPIED);
        slots.save(targetSlot);
        setDebouncerOccupiedAfterCommit(actualSlotId, true);
        changedSlots.add(new ChangedSlot(actualSlotId, targetSlot.label(), SlotStatus.OCCUPIED, sessionId, session.getPlate()));

        Instant now = ensureNotBeforeEntry(clock.instant(), session.getEntryAt());
        ParkingSession domain = PersistenceMapper.toDomain(session);
        domain.relocateTo(actualSlotId, now);
        PersistenceMapper.applyDomain(domain, session);
        sessions.save(session);

        String note = (reason != null && !reason.isBlank()) ? reason.trim() : "Guard confirmed relocation";
        DecisionEventEntity event = explanationService.recordDecision(
                lotId,
                sessionId,
                "SESSION_RELOCATED",
                "Guard relocated " + displayPlate(session) + " to " + targetSlot.label() + ": " + note,
                "GuardManualRelocation",
                ExplanationDetails.empty(),
                now
        );
        eventPublisher.publish(new ParkingEvent.WrongSlotRemapped(
                lotId, sessionId, session.getAssignedSlotId(), actualSlotId, 1.0, now
        ));
        publishLotSlotUpdate(lotId, now, changedSlots);

        return new RelocateOutcome(
                sessionId,
                session.getPlate(),
                session.getAssignedSlotId(),
                actualSlotId,
                targetSlot.label(),
                now,
                session.getStatus(),
                event.getId()
        );
    }

    /**
     * Releases a slot back to {@code FREE} on exit unless {@code OUT_OF_SERVICE} or held by another active session.
     */
    @Transactional
    public SlotEntity releaseSlotForExit(long lotId, long slotId, long exitingSessionId) {
        SlotEntity slot = slots.findByIdForUpdate(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));
        boolean usedByOther = sessions.existsByLotIdAndActualSlotIdAndStatusAndIdNot(
                lotId, slotId, SessionStatus.ACTIVE, exitingSessionId
        ) || sessions.existsByLotIdAndAssignedSlotIdAndStatusAndParkedAtIsNullAndIdNot(
                lotId, slotId, SessionStatus.ACTIVE, exitingSessionId
        );
        if (!usedByOther && slot.getStatus() != SlotStatus.OUT_OF_SERVICE) {
            slot.setStatus(SlotStatus.FREE);
            slot = slots.save(slot);
            resetDebouncerAfterCommit(slotId);
        }
        return slot;
    }

    public void publishLotSlotUpdate(long lotId, Instant updatedAt, List<ChangedSlot> changedSlots) {
        long free = slots.countBySectionLotIdAndStatus(lotId, SlotStatus.FREE);
        long reserved = slots.countBySectionLotIdAndStatus(lotId, SlotStatus.RESERVED);
        long occupied = slots.countBySectionLotIdAndStatus(lotId, SlotStatus.OCCUPIED);
        long outOfService = slots.countBySectionLotIdAndStatus(lotId, SlotStatus.OUT_OF_SERVICE);
        eventPublisher.publishSlotUpdate(new SlotTopicUpdate(
                lotId, free, reserved, occupied, outOfService, updatedAt, changedSlots
        ));
    }

    public void clearDebouncersForSlots(java.util.Collection<Long> slotIds) {
        if (slotIds == null) {
            return;
        }
        slotIds.forEach(debouncers::remove);
    }

    private void resetDebouncerAfterCommit(long slotId) {
        runAfterCommit(() -> debouncers.remove(slotId));
    }

    private void setDebouncerOccupiedAfterCommit(long slotId, boolean occupied) {
        runAfterCommit(() -> debouncers.put(
                slotId,
                new OccupancyDebouncer(occupied, OccupancyDebouncer.DEFAULT_THRESHOLD)
        ));
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private Map<Long, VehicleFingerprint> loadFingerprints(List<ParkingSessionEntity> waitingEntities) {
        if (waitingEntities.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = waitingEntities.stream().map(ParkingSessionEntity::getId).toList();
        Map<Long, VehicleFingerprint> map = new HashMap<>();
        for (VehicleFingerprintEntity entity : fingerprints.findBySessionIdIn(ids)) {
            if (entity.getSessionId() != null) {
                map.putIfAbsent(entity.getSessionId(), PersistenceMapper.toFingerprint(entity.getVector()));
            }
        }
        return map;
    }

    private static List<ReidCandidateView> scoreCandidates(
            VehicleFingerprint observedFp,
            List<ParkingSessionEntity> waitingEntities,
            Map<Long, VehicleFingerprint> storedFps) {
        if (observedFp == null || waitingEntities.isEmpty()) {
            return List.of();
        }
        List<ReidCandidateView> scores = new ArrayList<>();
        for (ParkingSessionEntity ws : waitingEntities) {
            VehicleFingerprint fp = storedFps.get(ws.getId());
            if (fp != null && fp.dimension() == observedFp.dimension()) {
                scores.add(new ReidCandidateView(ws.getId(), ws.getPlate(), observedFp.similarity(fp)));
            }
        }
        scores.sort(Comparator.comparingDouble(ReidCandidateView::cosineScore).reversed()
                .thenComparingLong(ReidCandidateView::sessionId));
        return List.copyOf(scores);
    }

    private static ParkingSessionEntity findInList(List<ParkingSessionEntity> list, long id) {
        return list.stream()
                .filter(s -> s.getId().equals(id))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Session not found: " + id));
    }

    private static Instant ensureNotBeforeEntry(Instant candidate, Instant entryAt) {
        return candidate.isBefore(entryAt) ? entryAt : candidate;
    }

    private static String displayPlate(ParkingSessionEntity session) {
        return session.getPlate() != null ? session.getPlate() : session.getTicketCode();
    }

    private static String formatDouble(double val) {
        return "%.2f".formatted(val);
    }
}
