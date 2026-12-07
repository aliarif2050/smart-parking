package pk.edu.nust.mcs.parking.domain.analytics;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.apache.commons.math3.stat.descriptive.moment.Mean;

/**
 * Forecasts hourly lot occupancy using a recency-weighted 8-week same-weekday, same-hour mean
 * computed via Apache Commons Math {@link Mean#evaluate(double[], double[])}.
 */
public final class OccupancyForecaster {

    public static final int LOOKBACK_WEEKS = 8;
    public static final String MODEL_NAME = "WeightedWeekdayHourMean8W";
    private static final Mean MEAN = new Mean();

    private final ZoneId zone;

    /**
     * requires: none
     * effects:  constructs a forecaster evaluating local weekdays/hours in {@code Asia/Karachi}
     */
    public OccupancyForecaster() {
        this(ZoneId.of("Asia/Karachi"));
    }

    /**
     * requires: zone is non-null
     * effects:  constructs a forecaster evaluating local weekdays/hours in {@code zone}
     */
    public OccupancyForecaster(ZoneId zone) {
        // SC:PRECOND - reject null timezone
        if (zone == null) {
            throw new IllegalArgumentException("zone must not be null");
        }
        this.zone = zone;
    }

    /** Historical hourly occupancy percentage sample in {@code [0.0, 100.0]}. */
    public record OccupancySample(Instant timestamp, double occupancyPct) {
        /**
         * requires: timestamp is non-null and occupancyPct is in [0.0, 100.0]
         * effects:  constructs a validated occupancy sample
         */
        public OccupancySample {
            if (timestamp == null || !(occupancyPct >= 0.0 && occupancyPct <= 100.0)) {
                throw new IllegalArgumentException("timestamp and occupancyPct in [0, 100] required");
            }
        }
    }

    /** Forecasted occupancy percentage for one future hour. */
    public record ForecastPoint(Instant targetAt, int dayOfWeek, int hour, int predictedOccupancyPct) {
    }

    /** Aggregate forecast series with held-out mean absolute error. */
    public record ForecastSummary(String model, double maePct, List<ForecastPoint> points) {
        /**
         * requires: model and points are non-null
         * effects:  defensively copies {@code points}
         */
        // SC:REP-EXPOSURE - copy prevents callers mutating forecast output list
        public ForecastSummary {
            if (model == null || points == null) {
                throw new IllegalArgumentException("model and points must not be null");
            }
            points = List.copyOf(points);
        }
    }

    /**
     * requires: targetAt and history are non-null (with non-null elements)
     * effects:  computes recency-weighted mean occupancy percentage across the prior 1..8 weeks
     *           matching {@code targetAt}'s local weekday and hour (weight = 9 - weeksAgo);
     *           returns {@code 0.0} when no matching history exists
     */
    // SC:SPEC - explicit 8-week weighted weekday-hour forecasting rule
    public double predictOccupancyPct(Instant targetAt, List<OccupancySample> history) {
        if (targetAt == null || history == null) {
            throw new IllegalArgumentException("targetAt and history must not be null");
        }
        ZonedDateTime targetLocal = targetAt.atZone(zone);
        DayOfWeek targetDay = targetLocal.getDayOfWeek();
        int targetHour = targetLocal.getHour();

        // SC:STREAMS - filter matching weekday-hour samples within 8-week window and average per week
        Map<Integer, DoubleSummaryStatistics> byWeeksAgo = history.stream()
                .map(s -> {
                    if (s == null) {
                        throw new IllegalArgumentException("sample must not be null");
                    }
                    return s;
                })
                .filter(s -> s.timestamp().isBefore(targetAt))
                .map(s -> Map.entry(s.timestamp().atZone(zone), s.occupancyPct()))
                .filter(e -> e.getKey().getDayOfWeek() == targetDay && e.getKey().getHour() == targetHour)
                .map(e -> {
                    long days = ChronoUnit.DAYS.between(e.getKey().toLocalDate(), targetLocal.toLocalDate());
                    return Map.entry(days, e.getValue());
                })
                .filter(e -> e.getKey() >= 7 && e.getKey() <= LOOKBACK_WEEKS * 7L && e.getKey() % 7 == 0)
                .collect(Collectors.groupingBy(
                        e -> (int) (e.getKey() / 7L),
                        TreeMap::new,
                        Collectors.summarizingDouble(Map.Entry::getValue)
                ));

        if (byWeeksAgo.isEmpty()) {
            return 0.0;
        }

        double[] values = new double[byWeeksAgo.size()];
        double[] weights = new double[byWeeksAgo.size()];
        int idx = 0;
        for (Map.Entry<Integer, DoubleSummaryStatistics> entry : byWeeksAgo.entrySet()) {
            int weeksAgo = entry.getKey();
            values[idx] = entry.getValue().getAverage();
            weights[idx] = (double) (LOOKBACK_WEEKS + 1 - weeksAgo);
            idx++;
        }

        // SC:REUSE - Commons Math Mean.evaluate computes weighted arithmetic mean
        double result = MEAN.evaluate(values, weights);
        // SC:ASSERT - weighted average of values in [0, 100] must stay in [0, 100]
        assert result >= -1e-6 && result <= 100.0 + 1e-6 : "forecast out of bounds: " + result;
        return Math.clamp(result, 0.0, 100.0);
    }

    /**
     * requires: targetAt and history are non-null
     * effects:  returns forecasted occupancy rounded to an integer percentage {@code [0, 100]}
     */
    public int predictRoundedPct(Instant targetAt, List<OccupancySample> history) {
        double raw = predictOccupancyPct(targetAt, history);
        // SC:CAST-NARROW - narrows rounded percentage to int for dashboard chart display
        return (int) Math.round(raw);
    }

    /**
     * requires: history is non-null; heldOut is non-null and non-empty
     * effects:  returns mean absolute error (in percentage points) of predictions against {@code heldOut}
     */
    public double meanAbsoluteError(List<OccupancySample> history, List<OccupancySample> heldOut) {
        if (history == null || heldOut == null || heldOut.isEmpty()) {
            throw new IllegalArgumentException("history and non-empty heldOut samples are required");
        }
        double[] absErrors = new double[heldOut.size()];
        for (int i = 0; i < heldOut.size(); i++) {
            OccupancySample actual = heldOut.get(i);
            if (actual == null) {
                throw new IllegalArgumentException("heldOut sample must not be null");
            }
            double predicted = predictOccupancyPct(actual.timestamp(), history);
            absErrors[i] = Math.abs(predicted - actual.occupancyPct());
        }
        // SC:REUSE - Commons Math Mean computes arithmetic mean of absolute errors
        return MEAN.evaluate(absErrors);
    }

    /**
     * requires: startAt and history are non-null; {@code 1 <= horizonHours <= 168}
     * effects:  returns hourly forecast points starting at {@code startAt} and MAE over {@code heldOut}
     */
    public ForecastSummary forecast(
            Instant startAt,
            int horizonHours,
            List<OccupancySample> history,
            List<OccupancySample> heldOut) {
        if (startAt == null || history == null || horizonHours < 1 || horizonHours > 168) {
            throw new IllegalArgumentException("valid startAt, history, and horizonHours in 1..168 required");
        }
        List<ForecastPoint> points = new ArrayList<>(horizonHours);
        for (int h = 0; h < horizonHours; h++) {
            Instant target = startAt.plus(h, ChronoUnit.HOURS);
            ZonedDateTime local = target.atZone(zone);
            points.add(new ForecastPoint(
                    target,
                    local.getDayOfWeek().getValue(),
                    local.getHour(),
                    predictRoundedPct(target, history)
            ));
        }
        double mae = (heldOut == null || heldOut.isEmpty()) ? 0.0 : meanAbsoluteError(history, heldOut);
        return new ForecastSummary(MODEL_NAME, mae, points);
    }
}
