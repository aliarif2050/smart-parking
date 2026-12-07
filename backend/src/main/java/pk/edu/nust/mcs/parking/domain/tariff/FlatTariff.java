package pk.edu.nust.mcs.parking.domain.tariff;

import java.time.Duration;
import java.time.Instant;
import pk.edu.nust.mcs.parking.domain.money.Money;

/**
 * Single flat-rate tariff per stay beyond the grace period.
 *
 * <p>AF(price, grace) = tariff charging flat {@code price} when stay &gt; {@code grace}, else 0.
 * RI: price != null, grace != null, !grace.isNegative().
 */
public record FlatTariff(Money price, Duration grace) implements TariffPolicy {

    /**
     * requires: price and grace are non-null, grace is not negative
     * effects:  validates and constructs a flat tariff
     */
    public FlatTariff {
        if (price == null || grace == null || grace.isNegative()) {
            throw new IllegalArgumentException("price and non-negative grace are required");
        }
    }

    /**
     * requires: entry and exit are non-null and exit is not before entry
     * effects:  returns {@link Money#ZERO} within grace, otherwise {@code price}
     */
    // SC:POLY - flat-rate override invoked through TariffPolicy
    @Override
    public Money feeFor(Instant entry, Instant exit) {
        if (entry == null || exit == null) {
            throw new IllegalArgumentException("entry and exit are required");
        }
        if (exit.isBefore(entry)) {
            throw new IllegalArgumentException("exit before entry");
        }
        return TariffPolicy.withinGrace(entry, exit, grace) ? Money.ZERO : price;
    }
}
