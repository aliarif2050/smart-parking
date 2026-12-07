package pk.edu.nust.mcs.parking.domain.plate;

import java.util.Collection;
import java.util.List;
import org.apache.commons.text.similarity.LevenshteinDistance;

/**
 * Finds which open parking session an exit plate read belongs to using exact match first,
 * then a unique Levenshtein distance &lt;= 1 fuzzy match.
 */
public final class PlateMatcher {

    // SC:REUSE - tested library algorithm; threshold 1 returns -1 when strings are further apart
    private static final LevenshteinDistance AT_MOST_ONE = new LevenshteinDistance(1);

    private PlateMatcher() {
    }

    /** Outcome of matching an exit plate against open sessions. */
    // SC:SEALED - callers must handle all three matching outcomes exhaustively
    public sealed interface Result permits Matched, Ambiguous, NotFound {
    }

    /** Exact match or unique distance-1 fuzzy match. */
    public record Matched(PlateNumber plate, boolean exact) implements Result {
    }

    /** Multiple open plates within edit distance 1; guard must decide. */
    public record Ambiguous(List<PlateNumber> candidates) implements Result {
        /**
         * requires: candidates is non-null
         * effects:  defensively copies {@code candidates} into an unmodifiable list
         */
        // SC:REP-EXPOSURE - copy prevents later mutations to caller's list from leaking in
        public Ambiguous {
            if (candidates == null) {
                throw new IllegalArgumentException("candidates must not be null");
            }
            candidates = List.copyOf(candidates);
        }
    }

    /** No open plate matched exactly or within edit distance 1. */
    public record NotFound() implements Result {
    }

    /**
     * requires: read and open are non-null (and elements of open are non-null)
     * effects:  returns exact {@link Matched} if present; otherwise returns {@link Matched} with
     *           {@code exact=false} iff strictly one distinct open plate is within edit distance 1;
     *           returns {@link Ambiguous} for 2+ candidates, or {@link NotFound} for 0
     */
    // SC:SPEC - business rule: never guess among 2+ fuzzy exit candidates
    public static Result match(PlateNumber read, Collection<PlateNumber> open) {
        // SC:PRECOND - guard null arguments at domain boundary
        if (read == null || open == null) {
            throw new IllegalArgumentException("read and open plates must not be null");
        }
        if (open.contains(read)) {
            return new Matched(read, true);
        }
        // SC:STREAMS - declarative distinct filter over open session plates
        List<PlateNumber> near = open.stream()
                .distinct()
                .filter(p -> isNear(read, p))
                .toList();
        return switch (near.size()) {
            case 0 -> new NotFound();
            case 1 -> new Matched(near.getFirst(), false);
            default -> new Ambiguous(near);
        };
    }

    private static boolean isNear(PlateNumber a, PlateNumber b) {
        if (b == null) {
            throw new IllegalArgumentException("open plate must not be null");
        }
        // SC:BOXING - LevenshteinDistance.apply returns Integer, unboxed to int here
        int d = AT_MOST_ONE.apply(a.value(), b.value());
        // SC:ASSERT - verifies library contract: bounded LevenshteinDistance(1) yields -1, 0, or 1
        assert d >= -1 && d <= 1 : "unexpected distance " + d;
        return d != -1;
    }
}
