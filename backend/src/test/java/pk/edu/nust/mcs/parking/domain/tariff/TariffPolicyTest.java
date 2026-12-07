package pk.edu.nust.mcs.parking.domain.tariff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import pk.edu.nust.mcs.parking.domain.money.Money;

class TariffPolicyTest {

    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Duration GRACE_10M = Duration.ofMinutes(10);

    static Stream<Arguments> workedFeeTableCases_TC19() {
        TariffPolicy hourly = TariffPolicy.ofHourly(Money.ofRupees(50), GRACE_10M);
        TariffPolicy peak = new PeakTariff(
                Money.ofRupees(50),
                Money.ofRupees(80),
                LocalTime.of(17, 0),
                LocalTime.of(21, 0),
                GRACE_10M,
                KARACHI
        );
        TariffPolicy flat = new FlatTariff(Money.ofRupees(100), GRACE_10M);

        // 16:30 Asia/Karachi == 11:30 UTC
        Instant karachi1630 = Instant.parse("2026-11-15T11:30:00Z");

        return Stream.of(
                // Partition: within grace boundary (10m 00s) -> Rs 0
                Arguments.of("hourly_grace_exact_10m", hourly, karachi1630, karachi1630.plus(10, ChronoUnit.MINUTES), 0),
                // Partition: 1 second past grace (10m 01s) -> 1 started hour = Rs 50
                Arguments.of("hourly_past_grace_10m01s", hourly, karachi1630, karachi1630.plus(10, ChronoUnit.MINUTES).plusSeconds(1), 50),
                // Partition: exact hour boundary (60m 00s) -> 1 hour = Rs 50
                Arguments.of("hourly_exact_60m", hourly, karachi1630, karachi1630.plus(60, ChronoUnit.MINUTES), 50),
                // Partition: 1 second into second hour (60m 01s) -> 2 started hours = Rs 100
                Arguments.of("hourly_past_60m01s", hourly, karachi1630, karachi1630.plus(60, ChronoUnit.MINUTES).plusSeconds(1), 100),
                // Partition: mixed off-peak + peak (16:30 to 18:30 -> 50 + 80 = Rs 130)
                Arguments.of("peak_1630_to_1830", peak, karachi1630, karachi1630.plus(2, ChronoUnit.HOURS), 130),
                // Partition: flat rate over 5 hours -> Rs 100
                Arguments.of("flat_5h", flat, karachi1630, karachi1630.plus(5, ChronoUnit.HOURS), 100),
                // Partition: flat rate within grace -> Rs 0
                Arguments.of("flat_within_grace", flat, karachi1630, karachi1630.plus(10, ChronoUnit.MINUTES), 0)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("workedFeeTableCases_TC19")
    void calculatesExactFeesForWorkedExamples_TC19(
            String caseName,
            TariffPolicy policy,
            Instant entry,
            Instant exit,
            int expectedRupees) {
        assertThat(policy.feeFor(entry, exit)).isEqualTo(Money.ofRupees(expectedRupees));
    }

    @Test
    void exitBeforeEntryThrowsIllegalArgumentException_TC20() {
        Instant entry = Instant.parse("2026-11-15T12:00:00Z");
        Instant earlierExit = entry.minusSeconds(1);

        HourlyTariff hourly = new HourlyTariff(Money.ofRupees(50), GRACE_10M);
        FlatTariff flat = new FlatTariff(Money.ofRupees(100), GRACE_10M);
        PeakTariff peak = new PeakTariff(
                Money.ofRupees(50), Money.ofRupees(80),
                LocalTime.of(17, 0), LocalTime.of(21, 0), GRACE_10M, KARACHI);

        assertThatThrownBy(() -> hourly.feeFor(entry, earlierExit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exit before entry");
        assertThatThrownBy(() -> flat.feeFor(entry, earlierExit))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> peak.feeFor(entry, earlierExit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void zeroStayAndPeakBoundariesAndValidationWorkCorrectly() {
        Instant t1700 = Instant.parse("2026-11-15T12:00:00Z"); // 17:00 Karachi (peak start inclusive)
        Instant t2100 = Instant.parse("2026-11-15T16:00:00Z"); // 21:00 Karachi (peak end exclusive)

        PeakTariff peak = new PeakTariff(
                Money.ofRupees(50), Money.ofRupees(80),
                LocalTime.of(17, 0), LocalTime.of(21, 0), Duration.ZERO, KARACHI);

        // Zero stay -> 0 fee
        assertThat(TariffPolicy.startedHours(t1700, t1700)).isZero();
        assertThat(peak.feeFor(t1700, t1700)).isEqualTo(Money.ZERO);

        // 17:00-18:00 -> peak Rs 80; 21:00-22:00 -> off-peak Rs 50
        assertThat(peak.feeFor(t1700, t1700.plus(1, ChronoUnit.HOURS))).isEqualTo(Money.ofRupees(80));
        assertThat(peak.feeFor(t2100, t2100.plus(1, ChronoUnit.HOURS))).isEqualTo(Money.ofRupees(50));

        // Exhaustive switch describe
        assertThat(TariffPolicy.describe(TariffPolicy.ofHourly(Money.ofRupees(50), GRACE_10M))).contains("Hourly");
        assertThat(TariffPolicy.describe(new FlatTariff(Money.ofRupees(100), GRACE_10M))).contains("Flat");
        assertThat(TariffPolicy.describe(peak)).contains("Peak");

        // Invalid constructions & null preconditions
        assertThatThrownBy(() -> new PeakTariff(
                Money.ofRupees(50), Money.ofRupees(80),
                LocalTime.of(21, 0), LocalTime.of(17, 0), GRACE_10M, KARACHI))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HourlyTariff(Money.ofRupees(50), Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FlatTariff(null, GRACE_10M))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TariffPolicy.describe(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TariffPolicy.withinGrace(t1700, t1700, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
