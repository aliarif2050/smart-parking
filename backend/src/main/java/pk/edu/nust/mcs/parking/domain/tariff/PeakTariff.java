package pk.edu.nust.mcs.parking.domain.tariff;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import pk.edu.nust.mcs.parking.domain.money.Money;

/**
 * Peak/off-peak hourly tariff where peak hours are {@code [peakStart, peakEnd)} in {@code zone}.
 * Each started hour is priced by the local wall-clock time at which that hour begins.
 *
 * <p>AF(...) = sum over each started hour of {@code peak} if hour start is in [peakStart, peakEnd), else {@code offPeak}.
 * RI: offPeak, peak, peakStart, peakEnd, grace, zone are non-null; peakStart &lt; peakEnd; !grace.isNegative().
 */
public record PeakTariff(
        Money offPeak,
        Money peak,
        LocalTime peakStart,
        LocalTime peakEnd,
        Duration grace,
        ZoneId zone) implements TariffPolicy {

    /**
     * requires: all fields non-null, peakStart strictly before peakEnd, grace non-negative
     * effects:  validates and constructs a peak tariff
     */
    public PeakTariff {
        if (offPeak == null || peak == null || peakStart == null || peakEnd == null
                || grace == null || zone == null || grace.isNegative()) {
            throw new IllegalArgumentException("all peak tariff parameters must be valid and non-null");
        }
        if (!peakStart.isBefore(peakEnd)) {
            throw new IllegalArgumentException("empty peak period");
        }
    }

    /**
     * requires: entry and exit are non-null and exit is not before entry
     * effects:  returns {@link Money#ZERO} within grace, otherwise sums peak/off-peak rates per started hour
     */
    // SC:POLY - peak-aware override invoked dynamically via TariffPolicy
    @Override
    public Money feeFor(Instant entry, Instant exit) {
        int hours = TariffPolicy.startedHours(entry, exit);
        if (TariffPolicy.withinGrace(entry, exit, grace)) {
            return Money.ZERO;
        }
        Money total = Money.ZERO;
        for (int i = 0; i < hours; i++) {
            LocalTime t = entry.plus(Duration.ofHours(i)).atZone(zone).toLocalTime();
            boolean isPeak = !t.isBefore(peakStart) && t.isBefore(peakEnd);
            total = total.plus(isPeak ? peak : offPeak);
        }
        return total;
    }
}
