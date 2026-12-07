package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.application.ExplanationService.ExplanationDetails;
import pk.edu.nust.mcs.parking.application.ExplanationService.PlateVotingView;
import pk.edu.nust.mcs.parking.application.ExplanationService.RawReadView;
import pk.edu.nust.mcs.parking.application.SlotService.AllocatedSlot;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.ChangedSlot;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.GateDisplayUpdate;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.LotFullException;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.domain.plate.PlateNormalizer;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.ParkingSession;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.vision.PlateVoter;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.qr.QrTicketGenerator;

/**
 * Orchestrates automated camera entry and manual/QR entry (F1), enforcing voting,
 * confidence/format gates, duplicate prevention, flagged-plate alerts, slot allocation,
 * and post-commit guidance display updates.
 */
@Service
public class EntryService {

    public static final double MIN_ACCEPT_CONFIDENCE = 0.80;
    private static final Set<SessionStatus> OPEN_STATUSES = Set.of(SessionStatus.ACTIVE, SessionStatus.AWAITING_PAYMENT);

    private final PlateRecognizer plateRecognizer;
    private final LotQueryService lotQueryService;
    private final ParkingSessionRepository sessions;
    private final PlateReadRepository plateReads;
    private final FlaggedPlateRepository flaggedPlates;
    private final SlotRepository slots;
    private final SlotService slotService;
    private final AlertService alertService;
    private final ExplanationService explanationService;
    private final EventPublisher eventPublisher;
    private final QrTicketGenerator qrTicketGenerator;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public EntryService(
            PlateRecognizer plateRecognizer,
            LotQueryService lotQueryService,
            ParkingSessionRepository sessions,
            PlateReadRepository plateReads,
            FlaggedPlateRepository flaggedPlates,
            SlotRepository slots,
            SlotService slotService,
            AlertService alertService,
            ExplanationService explanationService,
            EventPublisher eventPublisher,
            QrTicketGenerator qrTicketGenerator,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.plateRecognizer = plateRecognizer;
        this.lotQueryService = lotQueryService;
        this.sessions = sessions;
        this.plateReads = plateReads;
        this.flaggedPlates = flaggedPlates;
        this.slots = slots;
        this.slotService = slotService;
        this.alertService = alertService;
        this.explanationService = explanationService;
        this.eventPublisher = eventPublisher;
        this.qrTicketGenerator = qrTicketGenerator;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public record SessionView(
            long id,
            long lotId,
            String plate,
            String ticketCode,
            long assignedSlotId,
            String assignedSlotLabel,
            Long bookingId,
            Instant entryAt,
            SessionStatus status,
            String source) {
    }

    public record EntryCameraOutcome(
            String outcome,
            String rawText,
            String normalisedPlate,
            double confidence,
            boolean flagged,
            Long alertId,
            long eventId,
            SessionView session) {
    }

    public record EntryManualOutcome(
            SessionView session,
            boolean flagged,
            Long alertId,
            long eventId) {
    }

    /**
     * Automated camera/simulated entry flow.
     */
    // SC:OVERLOAD - camera entry overload taking CapturedFrame and voting/gating OCR reads
    public EntryCameraOutcome enter(String gateId, CapturedFrame frame) throws PlateRecognitionException {
        if (frame == null) {
            throw new IllegalArgumentException("frame must not be null");
        }
        ParkingLotEntity lot = lotQueryService.resolveLotByGateId(gateId);
        // Perform external recognition outside DB transaction so no connection is held during HTTP timeout
        List<RecognizedRead> recognized = plateRecognizer.recognize(frame);
        String source = pk.edu.nust.mcs.parking.application.replay.ReplayContext.current() != null
                ? "REPLAY"
                : ((frame.imageBytes() != null && frame.imageBytes().length > 0) ? "CAMERA" : "SIMULATED");

        try {
            return transactionTemplate.execute(status -> processRecognizedEntry(lot, gateId, source, recognized));
        } catch (LotFullException ex) {
            alertService.raiseIfAbsent(
                    lot.getId(),
                    AlertType.LOT_FULL,
                    AlertType.LOT_FULL.defaultSeverity(),
                    "Lot " + lot.getName() + " is full; entry rejected.",
                    null,
                    null
            );
            throw ex;
        }
    }

    /**
     * Manual guard entry overload for an explicit validated {@link PlateNumber}.
     */
    // SC:OVERLOAD - manual entry overload accepting a pre-validated PlateNumber
    public EntryManualOutcome enter(String gateId, PlateNumber plate) {
        if (plate == null) {
            throw new IllegalArgumentException("plate must not be null");
        }
        ParkingLotEntity lot = lotQueryService.resolveLotByGateId(gateId);
        PlateNormalizer.Result normalized = PlateNormalizer.normalize(plate, lot.getPlateFormat());
        if (!normalized.valid()) {
            throw new IllegalArgumentException(
                    "Plate " + plate.value() + " does not match lot format " + lot.getPlateFormat());
        }
        try {
            return transactionTemplate.execute(status -> {
                Instant now = clock.instant();
                AdmittedResult admitted = admitVehicle(
                        lot,
                        gateId,
                        normalized.plate(),
                        "MANUAL",
                        now,
                        "ENTRY_MANUAL",
                        "GuardManualEntry + PlateFormat(" + lot.getPlateFormat() + ") + NearestSlotAllocator",
                        ExplanationDetails.empty()
                );
                return new EntryManualOutcome(admitted.session(), admitted.flagged(), admitted.alertId(), admitted.eventId());
            });
        } catch (LotFullException ex) {
            alertService.raiseIfAbsent(
                    lot.getId(),
                    AlertType.LOT_FULL,
                    AlertType.LOT_FULL.defaultSeverity(),
                    "Lot " + lot.getName() + " is full; entry rejected.",
                    null,
                    null
            );
            throw ex;
        }
    }

    /**
     * Issues an anonymous QR ticket entry without a plate when camera OCR fails or is unavailable.
     */
    public EntryManualOutcome issueQrTicket(String gateId) {
        ParkingLotEntity lot = lotQueryService.resolveLotByGateId(gateId);
        try {
            return transactionTemplate.execute(status -> {
                Instant now = clock.instant();
                AdmittedResult admitted = admitVehicle(
                        lot,
                        gateId,
                        null,
                        "MANUAL",
                        now,
                        "ENTRY_QR_TICKET",
                        "ManualQrTicketIssuance + NearestSlotAllocator",
                        ExplanationDetails.empty()
                );
                return new EntryManualOutcome(admitted.session(), admitted.flagged(), admitted.alertId(), admitted.eventId());
            });
        } catch (LotFullException ex) {
            alertService.raiseIfAbsent(
                    lot.getId(),
                    AlertType.LOT_FULL,
                    AlertType.LOT_FULL.defaultSeverity(),
                    "Lot " + lot.getName() + " is full; entry rejected.",
                    null,
                    null
            );
            throw ex;
        }
    }

    private EntryCameraOutcome processRecognizedEntry(
            ParkingLotEntity lot,
            String gateId,
            String source,
            List<RecognizedRead> recognized) {
        Instant now = clock.instant();
        List<PlateVoter.Read> voterReads = new ArrayList<>();
        List<RawReadView> rawReadViews = new ArrayList<>();
        RecognizedRead bestRawRead = null;

        for (RecognizedRead r : recognized) {
            if (bestRawRead == null || r.confidence() > bestRawRead.confidence()) {
                bestRawRead = r;
            }
            String parsedNorm = null;
            try {
                PlateNumber candidate = PlateNumber.of(r.rawText());
                PlateNormalizer.Result repaired = PlateNormalizer.normalize(candidate, lot.getPlateFormat());
                parsedNorm = repaired.plate().value();
                voterReads.add(new PlateVoter.Read(repaired.plate(), r.confidence()));
            } catch (IllegalArgumentException ignored) {
                // Unparseable OCR junk contributes no vote and triggers manual review
            }
            rawReadViews.add(new RawReadView(gateId, r.tMs(), r.rawText(), parsedNorm, r.confidence(), r.cropPath()));
        }

        Optional<PlateVoter.Vote> elected = voterReads.isEmpty() ? Optional.empty() : PlateVoter.elect(voterReads);
        PlateNormalizer.Result normResult = elected
                .map(v -> PlateNormalizer.normalize(v.plate(), lot.getPlateFormat()))
                .orElse(null);

        boolean accepted = elected.isPresent()
                && elected.get().averageConfidence() >= MIN_ACCEPT_CONFIDENCE
                && normResult != null
                && normResult.valid();

        String representativeRaw = bestRawRead != null ? bestRawRead.rawText() : "";
        double representativeConf = elected.map(PlateVoter.Vote::averageConfidence)
                .orElse(bestRawRead != null ? bestRawRead.confidence() : 0.0);

        if (!accepted) {
            for (RecognizedRead r : recognized) {
                plateReads.save(new PlateReadEntity(
                        null, r.tMs(), r.cropPath(), gateId, r.rawText(), null,
                        r.confidence(), source, "REJECTED_LOW_CONFIDENCE", now
                ));
            }
            DecisionEventEntity event = explanationService.recordDecision(
                    lot.getId(),
                    null,
                    "ENTRY_MANUAL_REQUIRED",
                    "Plate read '" + representativeRaw + "' rejected (confidence "
                            + "%.2f".formatted(representativeConf) + ", format=" + lot.getPlateFormat()
                            + "); manual guard entry required.",
                    "PlateVoter + ConfidenceGate(>=0.80) + PlateFormat(" + lot.getPlateFormat() + ")",
                    new ExplanationDetails(
                            rawReadViews,
                            new PlateVotingView(
                                    normResult != null ? normResult.plate().value() : null,
                                    representativeConf,
                                    false
                            ),
                            null,
                            null
                    ),
                    now
            );
            AlertService.AlertView alert = alertService.raiseIfAbsent(
                    lot.getId(),
                    AlertType.MISREAD_PLATE,
                    AlertType.MISREAD_PLATE.defaultSeverity(),
                    "Low confidence or invalid plate read at gate " + gateId + ": '" + representativeRaw + "'",
                    null,
                    event.getId()
            );
            return new EntryCameraOutcome(
                    "MANUAL_REQUIRED",
                    representativeRaw,
                    null,
                    representativeConf,
                    false,
                    alert.id(),
                    event.getId(),
                    null
            );
        }

        PlateNumber acceptedPlate = normResult.plate();
        for (RecognizedRead r : recognized) {
            plateReads.save(new PlateReadEntity(
                    null, r.tMs(), r.cropPath(), gateId, r.rawText(), acceptedPlate.value(),
                    r.confidence(), source, "ACCEPTED", now
            ));
        }

        ExplanationDetails details = new ExplanationDetails(
                rawReadViews,
                new PlateVotingView(acceptedPlate.value(), representativeConf, true),
                null,
                null
        );
        AdmittedResult admitted = admitVehicle(
                lot,
                gateId,
                acceptedPlate,
                source,
                now,
                "ENTRY_ACCEPTED",
                "PlateVoter + PlateNormalizer(" + lot.getPlateFormat() + ") + NearestSlotAllocator",
                details
        );

        return new EntryCameraOutcome(
                "ACCEPTED",
                representativeRaw,
                acceptedPlate.value(),
                representativeConf,
                admitted.flagged(),
                admitted.alertId(),
                admitted.eventId(),
                admitted.session()
        );
    }

    private record AdmittedResult(SessionView session, boolean flagged, Long alertId, long eventId) {
    }

    private AdmittedResult admitVehicle(
            ParkingLotEntity lot,
            String gateId,
            PlateNumber plateOrNull,
            String source,
            Instant now,
            String eventType,
            String ruleApplied,
            ExplanationDetails details) {
        long lotId = lot.getId();
        if (plateOrNull != null && sessions.existsByLotIdAndPlateAndStatusIn(lotId, plateOrNull.value(), OPEN_STATUSES)) {
            throw new DuplicateResourceException(
                    "Active session already exists for plate " + plateOrNull.value() + " in lot " + lot.getName());
        }

        AllocatedSlot allocated = slotService.allocateNearestSlot(lotId, plateOrNull, now);
        SlotEntity assignedSlot = allocated.slot();
        String ticketCode = qrTicketGenerator.generateTicketCode(lotId, now);
        pk.edu.nust.mcs.parking.application.replay.ReplayContext replayContext =
                pk.edu.nust.mcs.parking.application.replay.ReplayContext.current();
        ParkingSession domain = ParkingSession.open(
                lotId,
                plateOrNull,
                ticketCode,
                assignedSlot.getId(),
                allocated.bookingId(),
                now,
                replayContext != null ? "REPLAY" : source
        );
        ParkingSessionEntity savedSession = sessions.save(
                PersistenceMapper.toNewEntity(domain, replayContext != null ? replayContext.runId() : null));

        String plateLabel = plateOrNull != null ? plateOrNull.value() : ticketCode;
        String summary = "ENTRY: %s accepted, session %d opened -> %s."
                .formatted(plateLabel, savedSession.getId(), assignedSlot.label());
        DecisionEventEntity event = explanationService.recordDecision(
                lotId,
                savedSession.getId(),
                eventType,
                summary,
                ruleApplied,
                details,
                now
        );

        boolean flagged = false;
        Long alertId = null;
        if (plateOrNull != null) {
            Optional<FlaggedPlateEntity> flaggedMatch = flaggedPlates.findByPlateAndActiveTrue(plateOrNull.value());
            if (flaggedMatch.isPresent()) {
                flagged = true;
                AlertService.AlertView alert = alertService.raiseIfAbsent(
                        lotId,
                        AlertType.FLAGGED_PLATE,
                        AlertSeverity.HIGH,
                        "Flagged plate " + plateOrNull.value() + " entered " + lot.getName()
                                + ": " + flaggedMatch.get().getReason(),
                        savedSession.getId(),
                        event.getId()
                );
                alertId = alert.id();
            }
        }

        long remainingFree = slots.countBySectionLotIdAndStatus(lotId, SlotStatus.FREE);
        if (remainingFree == 0) {
            AlertService.AlertView fullAlert = alertService.raiseIfAbsent(
                    lotId,
                    AlertType.LOT_FULL,
                    AlertType.LOT_FULL.defaultSeverity(),
                    "Parking lot " + lot.getName() + " is now full (0 free slots remaining).",
                    null,
                    event.getId()
            );
            if (alertId == null) {
                alertId = fullAlert.id();
            }
        }

        eventPublisher.publish(new ParkingEvent.VehicleEntered(
                lotId, savedSession.getId(), plateOrNull, assignedSlot.getId(), now
        ));
        slotService.publishLotSlotUpdate(lotId, now, List.of(
                new ChangedSlot(
                        assignedSlot.getId(),
                        assignedSlot.label(),
                        assignedSlot.getStatus(),
                        savedSession.getId(),
                        savedSession.getPlate()
                )
        ));
        eventPublisher.publishGateDisplay(new GateDisplayUpdate(
                gateId,
                lotId,
                "ASSIGNED",
                assignedSlot.displayLabel(),
                assignedSlot.getSection().getCode(),
                assignedSlot.getNumber(),
                maskPlate(savedSession.getPlate()),
                savedSession.getTicketCode(),
                null,
                "Proceed to " + assignedSlot.displayLabel(),
                now,
                event.getId()
        ));

        SessionView view = new SessionView(
                savedSession.getId(),
                lotId,
                savedSession.getPlate(),
                savedSession.getTicketCode(),
                assignedSlot.getId(),
                assignedSlot.label(),
                savedSession.getBookingId(),
                savedSession.getEntryAt(),
                savedSession.getStatus(),
                savedSession.getSource()
        );
        return new AdmittedResult(view, flagged, alertId, event.getId());
    }

    /**
     * Masks a license plate for public entrance guidance displays (e.g., {@code ABC123 -> A**-123}).
     */
    public static String maskPlate(String normalizedPlate) {
        if (normalizedPlate == null || normalizedPlate.isBlank()) {
            return "QR-TICKET";
        }
        int firstDigit = -1;
        for (int i = 0; i < normalizedPlate.length(); i++) {
            if (Character.isDigit(normalizedPlate.charAt(i))) {
                firstDigit = i;
                break;
            }
        }
        if (firstDigit > 0 && firstDigit < normalizedPlate.length()) {
            String letters = normalizedPlate.substring(0, firstDigit);
            String tail = normalizedPlate.substring(firstDigit);
            String maskedPrefix = letters.charAt(0) + "*".repeat(Math.max(1, letters.length() - 1));
            return maskedPrefix + "-" + tail;
        }
        if (normalizedPlate.length() <= 2) {
            return normalizedPlate.charAt(0) + "*";
        }
        return normalizedPlate.charAt(0) + "**-" + normalizedPlate.substring(normalizedPlate.length() - 2);
    }
}
