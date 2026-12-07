package pk.edu.nust.mcs.parking.domain.tariff;

import java.time.Duration;
import java.time.Instant;
import pk.edu.nust.mcs.parking.domain.money.Money;

/**
 * Per-started-hour tariff with a configurable free grace period.
 *
 * <p>AF(rate, grace) = tariff charging {@code rate} per started hour when stay &gt; {@code grace}, else 0.
 * RI: rate != null, grace != null, !grace.isNegative().
 */
// SC:IMMUTABLE - record with immutable Money and Duration fields
public record HourlyTariff(Money rate, Duration grace) implements TariffPolicy {

    /**
     * requires: rate and grace are non-null, grace is not negative
     * effects:  validates and constructs an hourly tariff
     */
    public HourlyTariff {
        // SC:PRECOND - reject null components or negative grace duration
        if (rate == null || grace == null || grace.isNegative()) {
            throw new IllegalArgumentException("rate and non-negative grace are required");
        }
    }

    /**
     * requires: entry and exit are non-null and exit is not before entry
     * effects:  returns {@link Money#ZERO} within grace, otherwise {@code rate * startedHours(entry, exit)}
     */
    // SC:POLY - dynamic dispatch through TariffPolicy interface
    @Override
    public Money feeFor(Instant entry, Instant exit) {
        int hours = TariffPolicy.startedHours(entry, exit);
        return TariffPolicy.withinGrace(entry, exit, grace) ? Money.ZERO : rate.times(hours);
    }
}
