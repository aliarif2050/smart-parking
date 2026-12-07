package pk.edu.nust.mcs.parking.domain.vision;

import java.util.Comparator;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;

/**
 * Combines multiple per-frame OCR plate reads from a single gate passage into one elected plate.
 */
public final class PlateVoter {

    private PlateVoter() {
    }

    /** One raw OCR observation normalized to a {@link PlateNumber} with confidence in {@code [0.0, 1.0]}. */
    public record Read(PlateNumber plate, double confidence) {
        /**
         * requires: plate is non-null and confidence is in [0.0, 1.0]
         * effects:  constructs a validated plate read
         */
        public Read {
            // SC:PRECOND - negated range test rejects NaN and Infinity as well as out-of-range numbers
            if (plate == null || !(confidence >= 0.0 && confidence <= 1.0)) {
                throw new IllegalArgumentException("non-null plate and confidence in [0, 1] required");
            }
        }
    }

    /** Elected winning plate and mean confidence across its supporting reads. */
    public record Vote(PlateNumber plate, double averageConfidence) {
    }

    private record Tally(PlateNumber plate, DoubleSummaryStatistics stats) {
    }

    /**
     * requires: reads is non-null and contains no null elements
     * effects:  elects the plate with strictly highest summed confidence and returns its average
     *           confidence, or {@link Optional#empty()} if reads are empty or top totals tie
     */
    // SC:OPTIONAL - no clear winner is a normal domain outcome, neither null nor an exception
    // SC:SPEC - explicit multi-frame plate voting contract (ties go to guard)
    public static Optional<Vote> elect(List<Read> reads) {
        if (reads == null) {
            throw new IllegalArgumentException("reads must not be null");
        }
        // SC:REUSE - JDK groupingBy + summarizingDouble aggregates sum, count, and mean in one pass
        Map<PlateNumber, DoubleSummaryStatistics> byPlate = reads.stream()
                .map(r -> {
                    if (r == null) {
                        throw new IllegalArgumentException("read element must not be null");
                    }
                    return r;
                })
                .collect(Collectors.groupingBy(Read::plate, Collectors.summarizingDouble(Read::confidence)));

        // SC:STREAMS - rank distinct candidate plates by summed confidence
        List<Tally> ranked = byPlate.entrySet().stream()
                .map(e -> new Tally(e.getKey(), e.getValue()))
                // SC:COMPARE - sort highest total confidence first
                .sorted(Comparator.comparingDouble((Tally t) -> t.stats().getSum()).reversed())
                .toList();

        if (ranked.isEmpty()) {
            return Optional.empty();
        }
        Tally best = ranked.getFirst();
        if (ranked.size() > 1 && best.stats().getSum() - ranked.get(1).stats().getSum() < 1e-9) {
            return Optional.empty();
        }
        double average = Math.min(1.0, best.stats().getAverage());
        // SC:ASSERT - postcondition: average of numbers in [0, 1] stays non-negative
        assert average >= 0.0 : "negative confidence";
        return Optional.of(new Vote(best.plate(), average));
    }
}
