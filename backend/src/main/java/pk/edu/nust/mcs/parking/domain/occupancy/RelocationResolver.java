package pk.edu.nust.mcs.parking.domain.occupancy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.domain.vision.VehicleMatcher;

/**
 * Resolves which unparked active session belongs to a slot that just transitioned to {@code OCCUPIED}.
 *
 * <p>Resolution order (per §5 F2 and §8.6):
 * 1) Session already assigned to {@code observedSlotId} -> {@link ConfirmedAssigned}.
 * 2) Zero waiting sessions -> {@link UnknownVehicle}.
 * 3) One waiting session -> {@link AutoRemappedSingle} (wrong-slot auto-remap).
 * 4) Multiple waiting sessions -> {@link VehicleMatcher} re-ID decision; remaps on clear match,
 *    otherwise escalates {@link AskGuard}.
 */
public final class RelocationResolver {

    private final VehicleMatcher matcher;

    /**
     * requires: minScore and minMargin are finite
     * effects:  constructs a resolver backed by {@link VehicleMatcher.Cosine}
     */
    // SC:CAST-UP - assigns Cosine record to VehicleMatcher strategy interface
    public RelocationResolver(double minScore, double minMargin) {
        this(new VehicleMatcher.Cosine(minScore, minMargin));
    }

    /**
     * requires: matcher is non-null
     * effects:  constructs a resolver delegating multi-car ambiguity to {@code matcher}
     */
    public RelocationResolver(VehicleMatcher matcher) {
        // SC:PRECOND - guard null strategy dependency
        if (matcher == null) {
            throw new IllegalArgumentException("matcher must not be null");
        }
        this.matcher = matcher;
    }

    /** Unparked active session awaiting slot confirmation. */
    public record WaitingSession(long sessionId, long assignedSlotId, VehicleFingerprint fingerprint) {
        /**
         * requires: sessionId &gt; 0 and assignedSlotId &gt; 0
         * effects:  constructs a waiting session candidate (fingerprint may be null)
         */
        public WaitingSession {
            if (sessionId <= 0 || assignedSlotId <= 0) {
                throw new IllegalArgumentException("sessionId and assignedSlotId must be positive");
            }
        }
    }

    /** Sealed outcome of resolving an observed occupied slot. */
    // SC:SEALED - caller must handle every wrong-slot resolution branch
    public sealed interface Resolution
            permits ConfirmedAssigned, AutoRemappedSingle, AutoRemappedByReId, AskGuard, UnknownVehicle {
    }

    /** Vehicle parked in its own assigned slot. */
    public record ConfirmedAssigned(long sessionId) implements Resolution {
    }

    /** Single unparked vehicle parked in a different slot; remapped automatically. */
    public record AutoRemappedSingle(long sessionId, long previousSlotId, long actualSlotId) implements Resolution {
    }

    /** Multiple unparked vehicles present, but re-ID clearly identified one winner. */
    public record AutoRemappedByReId(long sessionId, long previousSlotId, long actualSlotId, double score)
            implements Resolution {
    }

    /** Guard must disambiguate among waiting vehicles. */
    public record AskGuard(long actualSlotId, List<Long> candidateSessionIds, String reason) implements Resolution {
        /**
         * requires: candidateSessionIds and reason are non-null
         * effects:  defensively copies {@code candidateSessionIds}
         */
        // SC:REP-EXPOSURE - immutable copy shields internal candidate ID list
        public AskGuard {
            if (candidateSessionIds == null || reason == null) {
                throw new IllegalArgumentException("candidateSessionIds and reason are required");
            }
            candidateSessionIds = List.copyOf(candidateSessionIds);
        }
    }

    /** Slot became occupied with no unparked session awaiting a slot. */
    public record UnknownVehicle(long actualSlotId) implements Resolution {
    }

    /**
     * requires: observedSlotId &gt; 0 and waiting is non-null (and contains no null elements)
     * effects:  determines whether the occupied slot confirms an assigned session, auto-remaps a wrong-slot
     *           session, escalates to the guard, or reports an unknown vehicle
     */
    // SC:SPEC - deterministic wrong-slot resolution rule
    public Resolution resolve(
            long observedSlotId,
            VehicleFingerprint observedFingerprint,
            List<WaitingSession> waiting) {
        if (observedSlotId <= 0 || waiting == null) {
            throw new IllegalArgumentException("observedSlotId > 0 and non-null waiting list are required");
        }
        for (WaitingSession ws : waiting) {
            if (ws == null) {
                throw new IllegalArgumentException("waiting session must not be null");
            }
            if (ws.assignedSlotId() == observedSlotId) {
                return new ConfirmedAssigned(ws.sessionId());
            }
        }
        if (waiting.isEmpty()) {
            return new UnknownVehicle(observedSlotId);
        }
        if (waiting.size() == 1) {
            WaitingSession only = waiting.getFirst();
            return new AutoRemappedSingle(only.sessionId(), only.assignedSlotId(), observedSlotId);
        }

        // SC:STREAMS - collect candidate session IDs for guard fallback display
        List<Long> candidateIds = waiting.stream().map(WaitingSession::sessionId).toList();
        if (observedFingerprint == null) {
            return new AskGuard(observedSlotId, candidateIds, "observed slot lacks appearance fingerprint");
        }
        Map<Long, VehicleFingerprint> fpMap = new LinkedHashMap<>();
        for (WaitingSession ws : waiting) {
            if (ws.fingerprint() == null) {
                return new AskGuard(observedSlotId, candidateIds, "waiting session lacks gate fingerprint");
            }
            fpMap.put(ws.sessionId(), ws.fingerprint());
        }

        VehicleMatcher.Decision decision = matcher.decide(observedFingerprint, fpMap);
        // SC:SEALED - exhaustive pattern switch over VehicleMatcher.Decision
        return switch (decision) {
            case VehicleMatcher.Match m -> {
                long prevSlotId = waiting.stream()
                        .filter(w -> w.sessionId() == m.sessionId())
                        .findFirst()
                        .orElseThrow()
                        .assignedSlotId();
                yield new AutoRemappedByReId(m.sessionId(), prevSlotId, observedSlotId, m.score());
            }
            case VehicleMatcher.AskGuard g -> new AskGuard(observedSlotId, candidateIds, g.reason());
        };
    }
}
