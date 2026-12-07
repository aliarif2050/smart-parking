package pk.edu.nust.mcs.parking.domain.analytics;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Aggregates lot occupancy samples into a 7-day by 24-hour percentage heatmap matrix.
 */
public final class HeatmapBuilder {

    public static final int DAYS_IN_WEEK = 7;
    public static final int HOURS_IN_DAY = 24;

    private HeatmapBuilder() {
    }

    /** One lot occupancy observation at an instant. */
    public record OccupancySample(Instant timestamp, int occupiedSlots) {
        /**
         * requires: timestamp is non-null and occupiedSlots &gt;= 0
         * effects:  constructs a validated occupancy snapshot
         */
        public OccupancySample {
            // SC:PRECOND - reject negative slot counts or missing timestamps
            if (timestamp == null || occupiedSlots < 0) {
                throw new IllegalArgumentException("timestamp and non-negative occupiedSlots required");
            }
        }
    }

    /** Summary cell for one {@code (dayOfWeek 1..7, hour 0..23)} bucket. */
    public record Cell(int dayOfWeek, int hour, int avgOccupancyPct, int sampleCount) {
    }

    /**
     * Immutable 7x24 occupancy heatmap result.
     *
     * <p>AF(matrix) = {@code matrix[dayIndex][hour]} is the rounded occupancy percentage (0..100)
     * for {@code DayOfWeek.of(dayIndex + 1)} at local {@code hour}.
     * RI: {@code matrix.length == 7} and every row has length 24 with values in {@code [0, 100]}.
     * Safety from rep exposure: the 2D array is deep-copied on construction and every export.
     */
    // SC:AF-RI - documents 7x24 matrix AF, RI, and deep-copy rep-exposure protection
    // SC:IMMUTABLE - callers cannot observe or mutate internal array state
    public static final class Heatmap {
        private final ZoneId zone;
        private final int[][] matrix;
        private final List<Cell> cells;

        private Heatmap(ZoneId zone, int[][] matrix, List<Cell> cells) {
            this.zone = zone;
            // SC:REP-EXPOSURE - defensive deep copy prevents caller mutations to internal 2D array
            this.matrix = deepCopy(matrix);
            this.cells = List.copyOf(cells);
        }

        private static int[][] deepCopy(int[][] source) {
            int[][] copy = new int[DAYS_IN_WEEK][];
            for (int d = 0; d < DAYS_IN_WEEK; d++) {
                copy[d] = source[d].clone();
            }
            return copy;
        }

        /**
         * requires: none
         * effects:  returns the timezone used to group timestamps
         */
        public ZoneId zone() {
            return zone;
        }

        /**
         * requires: none
         * effects:  returns a defensive 7x24 copy where row {@code 0..6} corresponds to Monday..Sunday
         */
        // SC:REP-EXPOSURE - returns a fresh deep copy so callers cannot alter internal state
        public int[][] matrix() {
            return deepCopy(matrix);
        }

        /**
         * requires: day is non-null and hour is in 0..23
         * effects:  returns rounded average occupancy percentage for {@code (day, hour)}
         */
        public int percentageAt(DayOfWeek day, int hour) {
            if (day == null || hour < 0 || hour >= HOURS_IN_DAY) {
                throw new IllegalArgumentException("valid DayOfWeek and hour in 0..23 required");
            }
            return matrix[day.getValue() - 1][hour];
        }

        /**
         * requires: none
         * effects:  returns unmodifiable list of all 168 {@link Cell} buckets in day/hour order
         */
        public List<Cell> cells() {
            return cells;
        }
    }

    /**
     * requires: totalSlots &gt; 0, zone non-null, samples non-null (each occupiedSlots &lt;= totalSlots)
     * effects:  builds a 7x24 rounded occupancy percentage {@link Heatmap} in {@code zone}
     */
    // SC:SPEC - explicit heatmap calculation contract (TC-25)
    public static Heatmap build(int totalSlots, ZoneId zone, List<OccupancySample> samples) {
        if (totalSlots <= 0 || zone == null || samples == null) {
            throw new IllegalArgumentException("positive totalSlots, zone, and samples list are required");
        }
        long[][] occupiedSums = new long[DAYS_IN_WEEK][HOURS_IN_DAY];
        int[][] counts = new int[DAYS_IN_WEEK][HOURS_IN_DAY];

        for (OccupancySample sample : samples) {
            if (sample == null) {
                throw new IllegalArgumentException("sample must not be null");
            }
            if (sample.occupiedSlots() > totalSlots) {
                throw new IllegalArgumentException("occupiedSlots exceeds totalSlots");
            }
            ZonedDateTime local = sample.timestamp().atZone(zone);
            int d = local.getDayOfWeek().getValue() - 1;
            int h = local.getHour();
            occupiedSums[d][h] += sample.occupiedSlots();
            counts[d][h]++;
        }

        int[][] matrix = new int[DAYS_IN_WEEK][HOURS_IN_DAY];
        List<Cell> cells = new ArrayList<>(DAYS_IN_WEEK * HOURS_IN_DAY);
        for (int d = 0; d < DAYS_IN_WEEK; d++) {
            for (int h = 0; h < HOURS_IN_DAY; h++) {
                int n = counts[d][h];
                int pct = 0;
                if (n > 0) {
                    // SC:CAST-WIDEN - widen divisor to double/long so percentage arithmetic cannot truncate early
                    double avgPct = (occupiedSums[d][h] * 100.0) / ((double) n * totalSlots);
                    // SC:CAST-NARROW - deliberately rounds occupancy percentage to int for dashboard heatmap
                    pct = (int) Math.round(avgPct);
                }
                matrix[d][h] = pct;
                cells.add(new Cell(d + 1, h, pct, n));
            }
        }
        return new Heatmap(zone, matrix, cells);
    }
}
