package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.commons.text.similarity.LevenshteinDistance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.application.ExplanationService.ExplanationDetails;
import pk.edu.nust.mcs.parking.application.ExplanationService.FuzzyMatchView;
import pk.edu.nust.mcs.parking.application.ExplanationService.PlateVotingView;
import pk.edu.nust.mcs.parking.application.ExplanationService.RawReadView;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.ChangedSlot;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.GateDisplayUpdate;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.error.SlotConflictException;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateMatcher;
import pk.edu.nust.mcs.parking.domain.plate.PlateNormalizer;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.ParkingSession;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffPolicy;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.domain.vision.PlateVoter;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;

/**
 * Orchestrates vehicle exit by camera or manual/QR ticket lookup (F1), fuzzy plate matching
 * via {@link PlateMatcher}, tariff fee calculation, slot release, and post-commit gate display updates.
 */
@Service
public class ExitService {

    private static final LevenshteinDistance LEVENSHTEIN = LevenshteinDistance.getDefaultInstance();

    private final PlateRecognizer plateRecognizer;
    private final LotQueryService lotQueryService;
    private final ParkingSessionRepository sessions;
    private final PlateReadRepository plateReads;
    private final SlotRepository slots;
    private final TariffRepository tariffs;
    private final BookingRepository bookings;
    private final SlotService slotService;
    private final AlertService alertService;
    private final ExplanationService explanationService;
    private final EventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public ExitService(
            PlateRecognizer plateRecognizer,
            LotQueryService lotQueryService,
            ParkingSessionRepository sessions,
            PlateReadRepository plateReads,
            SlotRepository slots,
            TariffRepository tariffs,
            BookingRepository bookings,
            SlotService slotService,
            AlertService alertService,
            ExplanationService explanationService,
            EventPublisher eventPublisher,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.plateRecognizer = plateRecognizer;
        this.lotQueryService = lotQueryService;
        this.sessions = sessions;
        this.plateReads = plateReads;
        this.slots = slots;
        this.tariffs = tariffs;
        this.bookings = bookings;
        this.slotService = slotService;
        this.alertService = alertService;
        this.explanationService = explanationService;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public record ExitSessionView(
            long id,
            String plate,
            String ticketCode,
            Instant entryAt,
            Instant exitAt,
            long durationMinutes,
            TariffType tariffType,
            long feePaisa,
            SessionStatus status,
            boolean barrierOpen) {
    }

    public record CandidateView(
            long sessionId,
            String plate,
            String assignedSlotLabel,
            Instant entryAt) {
    }

    public record ExitCameraOutcome(
            String outcome,
            String matchType,
            String rawText,
            String normalisedPlate,
            double confidence,
            long eventId,
            ExitSessionView session,
            List<CandidateView> candidates) {
    }

    public record ExitManualOutcome(
            ExitSessionView session,
            long eventId) {
    }

    /**
     * Automated camera/simulated exit flow with exact and unique distance-1 {@link PlateMatcher} resolution.
     */
    public ExitCameraOutcome exitByCamera(String gateId, CapturedFrame frame) throws PlateRecognitionException {
        if (frame == null) {
            throw new IllegalArgumentException("frame must not be null");
        }
        ParkingLotEntity lot = lotQueryService.resolveLotByGateId(gateId);
        List<RecognizedRead> recognized = plateRecognizer.recognize(frame);
        String source = pk.edu.nust.mcs.parking.application.replay.ReplayContext.current() != null
                ? "REPLAY"
                : ((frame.imageBytes() != null && frame.imageBytes().length > 0) ? "CAMERA" : "SIMULATED");

        return transactionTemplate.execute(status -> processRecognizedExit(lot, gateId, source, recognized));
    }

    private ExitCameraOutcome processRecognizedExit(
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
                // Invalid OCR read contributes no vote
            }
            rawReadViews.add(new RawReadView(gateId, r.tMs(), r.rawText(), parsedNorm, r.confidence(), r.cropPath()));
        }

        Optional<PlateVoter.Vote> elected = voterReads.isEmpty() ? Optional.empty() : PlateVoter.elect(voterReads);
        PlateNormalizer.Result normResult = elected
                .map(v -> PlateNormalizer.normalize(v.plate(), lot.getPlateFormat()))
                .orElse(null);

        String representativeRaw = bestRawRead != null ? bestRawRead.rawText() : "";
        double representativeConf = elected.map(PlateVoter.Vote::averageConfidence)
                .orElse(bestRawRead != null ? bestRawRead.confidence() : 0.0);

        boolean readable = elected.isPresent()
                && elected.get().averageConfidence() >= EntryService.MIN_ACCEPT_CONFIDENCE
                && normResult != null
                && normResult.valid();

        if (!readable) {
            for (RecognizedRead r : recognized) {
                plateReads.save(new PlateReadEntity(
                        null, r.tMs(), r.cropPath(), gateId, r.rawText(), null,
                        r.confidence(), source, "REJECTED_LOW_CONFIDENCE", now
                ));
            }
            DecisionEventEntity event = explanationService.recordDecision(
                    lot.getId(),
                    null,
                    "EXIT_MANUAL_REQUIRED",
                    "Exit plate read '" + representativeRaw + "' rejected (confidence "
                            + "%.2f".formatted(representativeConf) + "); manual lookup required.",
                    "PlateVoter + ConfidenceGate(>=0.80)",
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
            alertService.raiseIfAbsent(
                    lot.getId(),
                    AlertType.MISREAD_PLATE,
                    AlertType.MISREAD_PLATE.defaultSeverity(),
                    "Low confidence exit plate read at gate " + gateId + ": '" + representativeRaw + "'",
                    null,
                    event.getId()
            );
            return new ExitCameraOutcome(
                    "MANUAL_REQUIRED",
                    null,
                    representativeRaw,
                    null,
                    representativeConf,
                    event.getId(),
                    null,
                    List.of()
            );
        }

        PlateNumber readPlate = normResult.plate();
        List<ParkingSessionEntity> activeInLot =
                sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lot.getId(), SessionStatus.ACTIVE);
        Map<PlateNumber, ParkingSessionEntity> byPlate = new LinkedHashMap<>();
        for (ParkingSessionEntity s : activeInLot) {
            if (s.getPlate() != null) {
                byPlate.putIfAbsent(new PlateNumber(s.getPlate()), s);
            }
        }

        PlateMatcher.Result matchResult = PlateMatcher.match(readPlate, byPlate.keySet());
        // SC:SEALED - exhaustive handling of PlateMatcher.Result outcomes
        return switch (matchResult) {
            case PlateMatcher.NotFound notFound -> {
                for (RecognizedRead r : recognized) {
                    plateReads.save(new PlateReadEntity(
                            null, r.tMs(), r.cropPath(), gateId, r.rawText(), readPlate.value(),
                            r.confidence(), source, "NOT_FOUND", now
                    ));
                }
                throw new ResourceNotFoundException(
                        "No active session found matching plate " + readPlate.value() + " in lot " + lot.getName());
            }
            case PlateMatcher.Ambiguous ambiguous -> {
                for (RecognizedRead r : recognized) {
                    plateReads.save(new PlateReadEntity(
                            null, r.tMs(), r.cropPath(), gateId, r.rawText(), readPlate.value(),
                            r.confidence(), source, "AMBIGUOUS", now
                    ));
                }
                List<CandidateView> candidates = buildCandidateViews(ambiguous.candidates(), byPlate);
                List<String> candidateStrings = ambiguous.candidates().stream().map(PlateNumber::value).toList();
                DecisionEventEntity event = explanationService.recordDecision(
                        lot.getId(),
                        null,
                        "EXIT_AMBIGUOUS",
                        "Ambiguous exit read '" + readPlate.value() + "' matched multiple open sessions: "
                                + String.join(", ", candidateStrings) + ". Guard must choose.",
                        "PlateMatcher.Levenshtein(maxDistance=1 -> Ambiguous)",
                        new ExplanationDetails(
                                rawReadViews,
                                new PlateVotingView(readPlate.value(), representativeConf, true),
                                new FuzzyMatchView(readPlate.value(), null, 1, candidateStrings),
                                null
                        ),
                        now
                );
                yield new ExitCameraOutcome(
                        "AMBIGUOUS",
                        null,
                        representativeRaw,
                        readPlate.value(),
                        representativeConf,
                        event.getId(),
                        null,
                        candidates
                );
            }
            case PlateMatcher.Matched matched -> {
                for (RecognizedRead r : recognized) {
                    plateReads.save(new PlateReadEntity(
                            null, r.tMs(), r.cropPath(), gateId, r.rawText(), matched.plate().value(),
                            r.confidence(), source, "ACCEPTED", now
                    ));
                }
                ParkingSessionEntity session = byPlate.get(matched.plate());
                if (session == null) {
                    throw new ResourceNotFoundException("Active session disappeared for plate " + matched.plate().value());
                }
                int distance = matched.exact() ? 0 : LEVENSHTEIN.apply(readPlate.value(), matched.plate().value());
                ExplanationDetails details = new ExplanationDetails(
                        rawReadViews,
                        new PlateVotingView(readPlate.value(), representativeConf, true),
                        new FuzzyMatchView(
                                readPlate.value(),
                                matched.plate().value(),
                                distance,
                                List.of(matched.plate().value())
                        ),
                        null
                );
                SettledExit settled = settleSession(
                        lot,
                        gateId,
                        session,
                        now,
                        "EXIT_" + (matched.exact() ? "EXACT" : "FUZZY"),
                        matched.exact() ? "PlateMatcher.Exact + TariffPolicy" : "PlateMatcher.Levenshtein(d=1) + TariffPolicy",
                        details
                );
                yield new ExitCameraOutcome(
                        settled.session().status().name(),
                        matched.exact() ? "EXACT" : "FUZZY",
                        representativeRaw,
                        readPlate.value(),
                        representativeConf,
                        settled.eventId(),
                        settled.session(),
                        List.of()
                );
            }
        };
    }

    /**
     * Manual exit lookup by {@code sessionId}, QR {@code ticketCode} (TC-07), or {@code plate}.
     */
    public ExitManualOutcome exitManual(String gateId, Long sessionId, String ticketCode, String rawPlate) {
        boolean hasSessionId = sessionId != null;
        boolean hasTicket = ticketCode != null && !ticketCode.isBlank();
        boolean hasPlate = rawPlate != null && !rawPlate.isBlank();
        if (!hasSessionId && !hasTicket && !hasPlate) {
            throw new IllegalArgumentException("Provide sessionId, ticketCode, or plate");
        }

        ParkingLotEntity lot = lotQueryService.resolveLotByGateId(gateId);
        return transactionTemplate.execute(status -> {
            Instant now = clock.instant();
            ParkingSessionEntity targetSession;
            String ruleApplied;
            FuzzyMatchView fuzzyView = null;

            if (hasSessionId) {
                targetSession = sessions.findById(sessionId)
                        .filter(s -> s.getLotId().equals(lot.getId()))
                        .orElseThrow(() -> new ResourceNotFoundException("Session not found in lot: " + sessionId));
                if (targetSession.getStatus() != SessionStatus.ACTIVE) {
                    throw new IllegalTransitionException(targetSession.getStatus(), SessionStatus.AWAITING_PAYMENT);
                }
                ruleApplied = "ManualExitBySessionId + TariffPolicy";
            } else if (hasTicket) {
                String trimmedTicket = ticketCode.trim();
                targetSession = sessions.findByLotIdAndTicketCode(lot.getId(), trimmedTicket)
                        .orElseThrow(() -> new ResourceNotFoundException("Ticket code not found in lot: " + trimmedTicket));
                if (targetSession.getStatus() != SessionStatus.ACTIVE) {
                    throw new IllegalTransitionException(targetSession.getStatus(), SessionStatus.AWAITING_PAYMENT);
                }
                ruleApplied = "ManualExitByTicketCode + TariffPolicy";
            } else {
                PlateNumber lookupPlate = PlateNumber.of(rawPlate);
                List<ParkingSessionEntity> activeInLot =
                        sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lot.getId(), SessionStatus.ACTIVE);
                Map<PlateNumber, ParkingSessionEntity> byPlate = new LinkedHashMap<>();
                for (ParkingSessionEntity s : activeInLot) {
                    if (s.getPlate() != null) {
                        byPlate.putIfAbsent(new PlateNumber(s.getPlate()), s);
                    }
                }
                PlateMatcher.Result matchResult = PlateMatcher.match(lookupPlate, byPlate.keySet());
                switch (matchResult) {
                    case PlateMatcher.NotFound ignored -> throw new ResourceNotFoundException(
                            "No active session found matching plate " + lookupPlate.value());
                    case PlateMatcher.Ambiguous ambiguous -> throw new SlotConflictException(
                            "Multiple active sessions match " + lookupPlate.value() + "; select sessionId explicitly");
                    case PlateMatcher.Matched matched -> {
                        targetSession = byPlate.get(matched.plate());
                        int dist = matched.exact() ? 0 : LEVENSHTEIN.apply(lookupPlate.value(), matched.plate().value());
                        fuzzyView = new FuzzyMatchView(
                                lookupPlate.value(), matched.plate().value(), dist, List.of(matched.plate().value())
                        );
                        ruleApplied = matched.exact()
                                ? "ManualExitByPlate(Exact) + TariffPolicy"
                                : "ManualExitByPlate(Fuzzy d=1) + TariffPolicy";
                    }
                }
            }

            SettledExit settled = settleSession(
                    lot,
                    gateId,
                    targetSession,
                    now,
                    "EXIT_MANUAL",
                    ruleApplied,
                    new ExplanationDetails(List.of(), null, fuzzyView, null)
            );
            return new ExitManualOutcome(settled.session(), settled.eventId());
        });
    }

    private record SettledExit(ExitSessionView session, long eventId) {
    }

    private SettledExit settleSession(
            ParkingLotEntity lot,
            String gateId,
            ParkingSessionEntity entity,
            Instant exitAt,
            String eventType,
            String ruleApplied,
            ExplanationDetails details) {
        TariffEntity tariffEntity = tariffs.findFirstByLotIdOrderByIdAsc(lot.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Tariff not found for lot: " + lot.getId()));
        TariffPolicy policy = PersistenceMapper.toDomain(tariffEntity);

        ParkingSession domain = PersistenceMapper.toDomain(entity);
        Money fee = policy.feeFor(domain.entryAt(), exitAt);
        domain.beginExit(exitAt, fee);
        if (fee.equals(Money.ZERO)) {
            domain.transitionTo(SessionStatus.CLOSED);
        }
        PersistenceMapper.applyDomain(domain, entity);
        entity = sessions.save(entity);

        if (domain.status() == SessionStatus.CLOSED && entity.getBookingId() != null) {
            bookings.findById(entity.getBookingId()).ifPresent(booking -> {
                if (booking.getStatus() == BookingStatus.CHECKED_IN) {
                    booking.setStatus(BookingStatus.COMPLETED);
                    bookings.save(booking);
                }
            });
        }

        long slotToFreeId = entity.getActualSlotId() != null ? entity.getActualSlotId() : entity.getAssignedSlotId();
        SlotEntity freedSlot = slotService.releaseSlotForExit(lot.getId(), slotToFreeId, entity.getId());

        long durationMinutes = Duration.between(entity.getEntryAt(), exitAt).toMinutes();
        boolean barrierOpen = domain.status() == SessionStatus.CLOSED;

        String label = entity.getPlate() != null ? entity.getPlate() : entity.getTicketCode();
        String summary = "EXIT: %s settled (%d min, %s, fee=%s, status=%s)."
                .formatted(label, durationMinutes, tariffEntity.getType(), fee, domain.status());
        DecisionEventEntity event = explanationService.recordDecision(
                lot.getId(),
                entity.getId(),
                eventType,
                summary,
                ruleApplied + " (" + tariffEntity.getType() + ", Asia/Karachi)",
                details,
                exitAt
        );

        eventPublisher.publish(new ParkingEvent.VehicleExited(
                lot.getId(), entity.getId(), domain.plate(), fee, exitAt
        ));
        slotService.publishLotSlotUpdate(lot.getId(), exitAt, List.of(
                new ChangedSlot(freedSlot.getId(), freedSlot.label(), freedSlot.getStatus(), null, null)
        ));
        eventPublisher.publishGateDisplay(new GateDisplayUpdate(
                gateId,
                lot.getId(),
                barrierOpen ? "EXIT_OPEN" : "AWAITING_PAYMENT",
                freedSlot.displayLabel(),
                freedSlot.getSection().getCode(),
                freedSlot.getNumber(),
                EntryService.maskPlate(entity.getPlate()),
                entity.getTicketCode(),
                fee.paisa(),
                barrierOpen ? "Thank you! Barrier open" : "Please pay " + fee,
                exitAt,
                event.getId()
        ));

        ExitSessionView view = new ExitSessionView(
                entity.getId(),
                entity.getPlate(),
                entity.getTicketCode(),
                entity.getEntryAt(),
                entity.getExitAt(),
                durationMinutes,
                tariffEntity.getType(),
                fee.paisa(),
                entity.getStatus(),
                barrierOpen
        );
        return new SettledExit(view, event.getId());
    }

    private List<CandidateView> buildCandidateViews(
            List<PlateNumber> candidates,
            Map<PlateNumber, ParkingSessionEntity> byPlate) {
        List<CandidateView> views = new ArrayList<>(candidates.size());
        for (PlateNumber plate : candidates) {
            ParkingSessionEntity session = byPlate.get(plate);
            if (session != null) {
                String slotLabel = slots.findById(session.getAssignedSlotId())
                        .map(SlotEntity::label)
                        .orElse("Slot-" + session.getAssignedSlotId());
                views.add(new CandidateView(session.getId(), session.getPlate(), slotLabel, session.getEntryAt()));
            }
        }
        return List.copyOf(views);
    }
}
