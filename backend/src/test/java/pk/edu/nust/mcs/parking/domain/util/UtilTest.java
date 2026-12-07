package pk.edu.nust.mcs.parking.domain.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;

class UtilTest {

    @Test
    void pageResultComputesPagesDefensiveCopiesAndMapsItems() {
        List<String> backing = new ArrayList<>(List.of("a", "b"));
        PageResult<String> page = new PageResult<>(backing, 0, 2, 5);
        backing.add("c");

        assertThat(page.items()).containsExactly("a", "b");
        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.hasNext()).isTrue();

        PageResult<Integer> mapped = page.map(String::length);
        assertThat(mapped.items()).containsExactly(1, 1);

        PageResult<String> last = new PageResult<>(List.of("e"), 2, 2, 5);
        assertThat(last.hasNext()).isFalse();

        PageResult<String> empty = new PageResult<>(List.of(), 0, 10, 0);
        assertThat(empty.totalPages()).isZero();
        assertThat(empty.hasNext()).isFalse();

        assertThatThrownBy(() -> new PageResult<>(null, 0, 10, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageResult<>(List.of(), -1, 10, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageResult<>(List.of(), 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void truthCsvReaderParsesValidFileAndReportsNumberAndTimestampParseErrors(@TempDir Path tempDir)
            throws IOException {
        Path csv = tempDir.resolve("truth.csv");
        Files.writeString(csv, """
                clip,true_plate,true_slot,t_ms,scenario_start
                entry_01,abc-123,,800,2026-11-15T11:30:00Z
                lot_01,,S1-07,4000,2026-11-15T11:31:00Z
                """, StandardCharsets.UTF_8);

        List<TruthCsvReader.TruthRow> rows = TruthCsvReader.read(csv);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).isEqualTo(new TruthCsvReader.TruthRow(
                "entry_01", PlateNumber.of("ABC123"), null, 800L, Instant.parse("2026-11-15T11:30:00Z")));
        assertThat(rows.get(1)).isEqualTo(new TruthCsvReader.TruthRow(
                "lot_01", null, "S1-07", 4000L, Instant.parse("2026-11-15T11:31:00Z")));

        // Invalid number in t_ms
        assertThatThrownBy(() -> TruthCsvReader.read(new StringReader("""
                clip,t_ms
                entry_01,not_a_number
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid t_ms integer at line 2");

        // Negative t_ms
        assertThatThrownBy(() -> TruthCsvReader.read(new StringReader("""
                clip,t_ms
                entry_01,-5
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative t_ms at line 2");

        // Invalid timestamp in scenario_start
        assertThatThrownBy(() -> TruthCsvReader.read(new StringReader("""
                clip,scenario_start
                entry_01,15-11-2026
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid ISO-8601 scenario_start at line 2");

        // Missing required header
        assertThatThrownBy(() -> TruthCsvReader.read(new StringReader("plate,slot\nABC123,S1-01\n")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
