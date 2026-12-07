package pk.edu.nust.mcs.parking.domain.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnalyticsTest {

    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");

    @Test
    void heatmapBuilderComputesExactRoundedPercentagesAndProtectsInternalMatrix_TC25() {
        // Monday 2026-11-16 17:00 Asia/Karachi = 12:00Z (occupied 8 and 9 out of 10 -> 85%)
        Instant mon17a = ZonedDateTime.of(2026, 11, 9, 17, 15, 0, 0, KARACHI).toInstant();
        Instant mon17b = ZonedDateTime.of(2026, 11, 16, 17, 45, 0, 0, KARACHI).toInstant();
        // Tuesday 2026-11-17 09:00 Asia/Karachi (occupied 3 out of 10 -> 30%)
        Instant tue09 = ZonedDateTime.of(2026, 11, 17, 9, 0, 0, 0, KARACHI).toInstant();

        HeatmapBuilder.Heatmap heatmap = HeatmapBuilder.build(10, KARACHI, List.of(
                new HeatmapBuilder.OccupancySample(mon17a, 8),
                new HeatmapBuilder.OccupancySample(mon17b, 9),
                new HeatmapBuilder.OccupancySample(tue09, 3)
        ));

        assertThat(heatmap.zone()).isEqualTo(KARACHI);
        assertThat(heatmap.percentageAt(DayOfWeek.MONDAY, 17)).isEqualTo(85);
        assertThat(heatmap.percentageAt(DayOfWeek.TUESDAY, 9)).isEqualTo(30);
        assertThat(heatmap.percentageAt(DayOfWeek.SUNDAY, 3)).isZero();
        assertThat(heatmap.cells()).hasSize(168);

        // Defensive copy verification
        int[][] exported = heatmap.matrix();
        exported[0][17] = 1;
        assertThat(heatmap.percentageAt(DayOfWeek.MONDAY, 17)).isEqualTo(85);

        assertThatThrownBy(() -> HeatmapBuilder.build(10, KARACHI,
                List.of(new HeatmapBuilder.OccupancySample(mon17a, 11))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> heatmap.percentageAt(DayOfWeek.MONDAY, 24))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void csvFormulaSanitizerNeutralizesDangerousLeadingCharacters_TC26() {
        assertThat(CsvFormulaSanitizer.sanitizeCell("=1+1")).isEqualTo("'=1+1");
        assertThat(CsvFormulaSanitizer.sanitizeCell("+cmd|' /C calc'!A0")).isEqualTo("'+cmd|' /C calc'!A0");
        assertThat(CsvFormulaSanitizer.sanitizeCell("-10+2")).isEqualTo("'-10+2");
        assertThat(CsvFormulaSanitizer.sanitizeCell("@SUM(1+1)")).isEqualTo("'@SUM(1+1)");

        assertThat(CsvFormulaSanitizer.sanitizeCell("ABC-123")).isEqualTo("ABC-123");
        assertThat(CsvFormulaSanitizer.sanitizeCell("")).isEmpty();
        assertThat(CsvFormulaSanitizer.sanitizeCell(null)).isEmpty();

        assertThat(CsvFormulaSanitizer.sanitizeRow(Arrays.asList("=1+1", "ABC-123", null)))
                .containsExactly("'=1+1", "ABC-123", "");
        assertThatThrownBy(() -> CsvFormulaSanitizer.sanitizeRow(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void occupancyForecasterWeightsRecentWeeksMoreAndComputesMae() {
        OccupancyForecaster forecaster = new OccupancyForecaster(KARACHI);
        Instant target = ZonedDateTime.of(2026, 11, 16, 17, 0, 0, 0, KARACHI).toInstant();

        // 1 week ago: 90% (weight 8); 2 weeks ago: 60% (weight 7); 9 weeks ago: ignored
        // Weighted mean = (90*8 + 60*7) / (8 + 7) = (720 + 420) / 15 = 76.0%
        List<OccupancyForecaster.OccupancySample> history = List.of(
                new OccupancyForecaster.OccupancySample(target.minus(7, ChronoUnit.DAYS), 90.0),
                new OccupancyForecaster.OccupancySample(target.minus(14, ChronoUnit.DAYS), 60.0),
                new OccupancyForecaster.OccupancySample(target.minus(63, ChronoUnit.DAYS), 10.0),
                new OccupancyForecaster.OccupancySample(target.minus(8, ChronoUnit.DAYS), 5.0)
        );

        assertThat(forecaster.predictOccupancyPct(target, history)).isCloseTo(76.0, within(1e-6));
        assertThat(forecaster.predictRoundedPct(target, history)).isEqualTo(76);

        // Held-out observation with actual 80.0 -> abs error = |76.0 - 80.0| = 4.0
        List<OccupancyForecaster.OccupancySample> heldOut = List.of(
                new OccupancyForecaster.OccupancySample(target, 80.0)
        );
        assertThat(forecaster.meanAbsoluteError(history, heldOut)).isCloseTo(4.0, within(1e-6));

        var summary = forecaster.forecast(target, 2, history, heldOut);
        assertThat(summary.model()).isEqualTo(OccupancyForecaster.MODEL_NAME);
        assertThat(summary.maePct()).isCloseTo(4.0, within(1e-6));
        assertThat(summary.points()).hasSize(2);
        assertThat(summary.points().getFirst().predictedOccupancyPct()).isEqualTo(76);

        // Empty match returns 0.0
        assertThat(forecaster.predictOccupancyPct(target.plus(2, ChronoUnit.HOURS), history)).isZero();

        var defaultForecaster = new OccupancyForecaster();
        assertThat(defaultForecaster.forecast(target, 1, history, List.of()).maePct()).isZero();
        assertThatThrownBy(() -> new OccupancyForecaster(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OccupancyForecaster.OccupancySample(target, 101.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> forecaster.meanAbsoluteError(history, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> forecaster.forecast(target, 0, history, heldOut))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
