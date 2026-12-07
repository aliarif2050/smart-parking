package pk.edu.nust.mcs.parking.domain.vision;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Strategy interface for matching an observed parked vehicle's appearance embedding against
 * unparked active sessions in the same parking lot.
 */
public interface VehicleMatcher {

    /** Sealed re-ID matching decision. */
    // SC:SEALED - callers must handle both automatic Match and AskGuard fallback
    sealed interface Decision permits Match, AskGuard {
    }

    /** Clear winning session exceeding minimum score and margin thresholds. */
    record Match(long sessionId, double score) implements Decision {
    }

    /** Insufficient confidence or look-alike candidates; guard chooses manually. */
    record AskGuard(String reason) implements Decision {
    }

    /**
     * requires: seen and waiting are non-null; waiting holds only unparked sessions of the same lot
     * effects:  returns {@link Match} if one candidate clearly wins, otherwise {@link AskGuard}
     */
    // SC:SPEC - explicit re-ID matching contract
    Decision decide(VehicleFingerprint seen, Map<Long, VehicleFingerprint> waiting);

    /**
     * requires: minScore is in [-1, 1] and minMargin &gt;= 0
     * effects:  returns the default cosine-similarity re-ID matcher
     */
    // SC:CAST-UP - returns Cosine record through VehicleMatcher interface
    static VehicleMatcher cosine(double minScore, double minMargin) {
        return new Cosine(minScore, minMargin);
    }

    /**
     * Accepts the highest-scoring waiting vehicle only when its cosine similarity is at least
     * {@code minScore} and ahead of the runner-up by at least {@code minMargin}.
     */
    record Cosine(double minScore, double minMargin) implements VehicleMatcher {

        private record Scored(long id, double score) {
        }

        /**
         * requires: minScore finite in [-1.0, 1.0]; minMargin finite &gt;= 0.0
         * effects:  constructs a calibrated cosine matcher
         */
        public Cosine {
            // SC:PRECOND - reject NaN or negative margin thresholds
            if (!(minScore >= -1.0 && minScore <= 1.0) || !(minMargin >= 0.0)) {
                throw new IllegalArgumentException("invalid matcher thresholds");
            }
        }

        /**
         * requires: seen and waiting are non-null (and waiting entries have non-null keys/values)
         * effects:  scores all candidates via cosine similarity and returns Match or AskGuard
         */
        // SC:POLY - cosine implementation dispatched through VehicleMatcher
        @Override
        public Decision decide(VehicleFingerprint seen, Map<Long, VehicleFingerprint> waiting) {
            if (seen == null || waiting == null) {
                throw new IllegalArgumentException("seen and waiting are required");
            }
            // SC:STREAMS - score and rank candidates deterministically
            List<Scored> ranked = waiting.entrySet().stream()
                    // SC:BOXING - Map.Entry Long key unboxes to primitive long here
                    .map(e -> {
                        if (e.getKey() == null || e.getValue() == null) {
                            throw new IllegalArgumentException("waiting session id and fingerprint must not be null");
                        }
                        return new Scored(e.getKey(), seen.similarity(e.getValue()));
                    })
                    // SC:COMPARE - highest score first, lowest sessionId breaks ties deterministically
                    .sorted(Comparator.comparingDouble(Scored::score).reversed()
                            .thenComparingLong(Scored::id))
                    .toList();
            if (ranked.isEmpty()) {
                return new AskGuard("no car is waiting to park");
            }
            Scored best = ranked.getFirst();
            if (best.score() < minScore) {
                return new AskGuard("no car looks similar enough");
            }
            if (ranked.size() > 1 && best.score() - ranked.get(1).score() < minMargin) {
                return new AskGuard("two cars look too alike");
            }
            return new Match(best.id(), best.score());
        }
    }
}
