package pk.edu.nust.mcs.parking.domain.tariff;

import java.time.Duration;
import java.time.Instant;
import pk.edu.nust.mcs.parking.domain.money.Money;

/**
 * Strategy for pricing one parking stay.
 */
// SC:SEALED - only these three tariff policies can exist, enabling exhaustive switches
public sealed interface TariffPolicy permits HourlyTariff, FlatTariff, PeakTariff {

    /**
     * requires: entry and exit are non-null and exit is not before entry
     * effects:  returns the calculated fee for the stay, never null
     */
    // SC:SPEC - behavioral contract implemented polymorphically by each tariff strategy
    Money feeFor(Instant entry, Instant exit);

    /**
     * requires: rate and grace are non-null and grace is not negative
     * effects:  returns an hourly {@link TariffPolicy}
     */
    // SC:CAST-UP - returns HourlyTariff through the TariffPolicy supertype
    static TariffPolicy ofHourly(Money rate, Duration grace) {
        return new HourlyTariff(rate, grace);
    }

    /**
     * requires: entry and exit are non-null and exit is not before entry
     * effects:  returns the number of started hours (0 for a zero-length stay);
     *           throws {@link IllegalArgumentException} if exit is before entry
     */
    static int startedHours(Instant entry, Instant exit) {
        // SC:PRECOND - entry/exit come from external requests or clocks
        if (entry == null || exit == null) {
            throw new IllegalArgumentException("entry and exit are required");
        }
        if (exit.isBefore(entry)) {
            throw new IllegalArgumentException("exit before entry");
        }
        Duration stay = Duration.between(entry, exit);
        long hours = stay.toHours();
        if (stay.compareTo(Duration.ofHours(hours)) > 0) {
            hours++;
        }
        // SC:CAST-NARROW - Math.toIntExact throws on overflow rather than silently truncating
        int result = Math.toIntExact(hours);
        // SC:ASSERT - postcondition: billed hours always cover the entire stay
        assert Duration.ofHours(result).compareTo(stay) >= 0 : "billed hours undercount stay";
        return result;
    }

    /**
     * requires: entry, exit, and grace are non-null, exit is not before entry, grace is not negative
     * effects:  returns true iff the stay duration is less than or equal to {@code grace}
     */
    static boolean withinGrace(Instant entry, Instant exit, Duration grace) {
        if (entry == null || exit == null || grace == null) {
            throw new IllegalArgumentException("entry, exit, and grace are required");
        }
        if (exit.isBefore(entry)) {
            throw new IllegalArgumentException("exit before entry");
        }
        if (grace.isNegative()) {
            throw new IllegalArgumentException("grace must not be negative");
        }
        return Duration.between(entry, exit).compareTo(grace) <= 0;
    }

    /**
     * requires: policy is non-null
     * effects:  returns a human-readable summary of the tariff rule
     */
    // SC:SEALED - exhaustive pattern-matching switch over permitted TariffPolicy subtypes
    static String describe(TariffPolicy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("policy is required");
        }
        return switch (policy) {
            case HourlyTariff h -> "Hourly " + h.rate() + "/hr (grace " + h.grace().toMinutes() + "m)";
            case FlatTariff f -> "Flat " + f.price() + " (grace " + f.grace().toMinutes() + "m)";
            case PeakTariff p -> "Peak " + p.peak() + " [" + p.peakStart() + "-" + p.peakEnd()
                    + "], off-peak " + p.offPeak() + " (grace " + p.grace().toMinutes() + "m)";
        };
    }
}
