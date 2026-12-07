package pk.edu.nust.mcs.parking.domain.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.domain.occupancy.OccupancyDebouncer;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.vision.VehicleMatcher.AskGuard;
import pk.edu.nust.mcs.parking.domain.vision.VehicleMatcher.Match;

class VisionAndSampleContractTest {

    @Test
    void vehicleFingerprintDefensivelyCopiesAndRejectsInvalidVectors() {
        float[] raw = {1.0f, 0.0f, 0.0f};
        VehicleFingerprint fp = new VehicleFingerprint(raw);
        raw[0] = 0.0f;
        raw[1] = 1.0f;
        assertThat(fp.toArray()).containsExactly(1.0, 0.0, 0.0);
        assertThat(fp.dimension()).isEqualTo(3);

        double[] exported = fp.toArray();
        exported[2] = 9.0;
        assertThat(fp.toArray()).containsExactly(1.0, 0.0, 0.0);

        VehicleFingerprint same = new VehicleFingerprint(new double[]{1.0, 0.0, 0.0});
        assertThat(fp).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(fp.similarity(same)).isCloseTo(1.0, within(1e-6));

        assertThatThrownBy(() -> new VehicleFingerprint((float[]) null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VehicleFingerprint(new float[]{})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VehicleFingerprint(new float[]{0.0f, 0.0f})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VehicleFingerprint(new float[]{Float.NaN, 1.0f})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fp.similarity(new VehicleFingerprint(new float[]{1.0f, 0.0f})))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void plateVoterElectsHighestTotalConfidenceAndHandlesTies_TC36() {
        PlateNumber abc123 = PlateNumber.of("ABC123");
        PlateNumber a8c123 = PlateNumber.of("A8C123");

        var elected = PlateVoter.elect(List.of(
                new PlateVoter.Read(abc123, 0.9),
                new PlateVoter.Read(abc123, 0.8),
                new PlateVoter.Read(a8c123, 0.6)
        ));
        assertThat(elected).isPresent();
        assertThat(elected.get().plate()).isEqualTo(abc123);
        assertThat(elected.get().averageConfidence()).isCloseTo(0.85, within(1e-6));

        // Exact tie -> empty Optional (send to guard)
        assertThat(PlateVoter.elect(List.of(
                new PlateVoter.Read(abc123, 0.85),
                new PlateVoter.Read(a8c123, 0.85)
        ))).isEmpty();

        assertThat(PlateVoter.elect(List.of())).isEmpty();
        assertThatThrownBy(() -> new PlateVoter.Read(abc123, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlateVoter.Read(abc123, 1.01)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void vehicleMatcherDistinguishesClearWinner_TC37_FromLookAlike_TC38() {
        VehicleMatcher matcher = VehicleMatcher.cosine(0.70, 0.10);
        VehicleFingerprint seen = new VehicleFingerprint(new float[]{1.0f, 0.0f, 0.0f});
        VehicleFingerprint car1 = new VehicleFingerprint(new float[]{0.99f, 0.10f, 0.0f});
        VehicleFingerprint car2 = new VehicleFingerprint(new float[]{0.20f, 0.98f, 0.0f});
        VehicleFingerprint lookAlike = new VehicleFingerprint(new float[]{0.98f, 0.14f, 0.0f});

        // TC-37: clear winner
        var win = matcher.decide(seen, Map.of(101L, car1, 102L, car2));
        assertThat(win).isInstanceOf(Match.class);
        assertThat(((Match) win).sessionId()).isEqualTo(101L);

        // TC-38: look-alikes within margin -> AskGuard
        var tie = matcher.decide(seen, Map.of(101L, car1, 102L, lookAlike));
        assertThat(tie).isInstanceOf(AskGuard.class);
        assertThat(((AskGuard) tie).reason()).contains("alike");

        // Below minScore -> AskGuard
        var low = matcher.decide(seen, Map.of(102L, car2));
        assertThat(low).isInstanceOf(AskGuard.class);

        // Empty waiting map -> AskGuard
        assertThat(matcher.decide(seen, Map.of())).isInstanceOf(AskGuard.class);
    }

    @Test
    void sharedVisionSchemaSampleResultsAgreeWithJavaDomainLogic() throws IOException {
        Path sampleDir = Path.of("..", "docs", "contracts", "sample_results").normalize();
        assertThat(Files.isDirectory(sampleDir)).isTrue();

        // 1. Validate plate_reads.jsonl via PlateVoter
        List<String> plateLines = Files.readAllLines(sampleDir.resolve("plate_reads.jsonl"));
        assertThat(plateLines).hasSize(5);

        List<PlateVoter.Read> entryReads = new ArrayList<>();
        List<PlateVoter.Read> exitReads = new ArrayList<>();
        for (String line : plateLines) {
            String clip = extractJsonString(line, "clip");
            String raw = extractJsonString(line, "raw");
            double conf = extractJsonDouble(line, "confidence");
            PlateVoter.Read read = new PlateVoter.Read(PlateNumber.of(raw), conf);
            if ("entry_01".equals(clip)) {
                entryReads.add(read);
            } else if ("exit_01".equals(clip)) {
                exitReads.add(read);
            }
        }
        var entryVote = PlateVoter.elect(entryReads).orElseThrow();
        var exitVote = PlateVoter.elect(exitReads).orElseThrow();
        assertThat(entryVote.plate()).isEqualTo(PlateNumber.of("ABC123"));
        assertThat(entryVote.averageConfidence()).isCloseTo(0.91, within(1e-6));
        assertThat(exitVote.plate()).isEqualTo(PlateNumber.of("ABC123"));
        assertThat(exitVote.averageConfidence()).isCloseTo(0.92, within(1e-6));

        // 2. Validate fingerprints.jsonl (512-dim, norm ~ 1.0)
        List<String> fpLines = Files.readAllLines(sampleDir.resolve("fingerprints.jsonl"));
        assertThat(fpLines).hasSize(2);
        Map<String, VehicleFingerprint> gateFingerprints = new LinkedHashMap<>();
        for (String line : fpLines) {
            String clip = extractJsonString(line, "clip");
            float[] vec = extractEmbedding(line);
            VehicleFingerprint fp = new VehicleFingerprint(vec);
            assertThat(fp.dimension()).isEqualTo(512);
            gateFingerprints.put(clip, fp);
        }

        // 3. Validate occupancy.jsonl -> S1-07 debounces OCCUPIED on 3rd consecutive true (t_ms 4000) & re-ID > 0.95
        List<String> occLines = Files.readAllLines(sampleDir.resolve("occupancy.jsonl"));
        assertThat(occLines).hasSize(10);
        OccupancyDebouncer debouncer = new OccupancyDebouncer();
        long confirmedAtMs = -1L;
        VehicleFingerprint slotFp = null;

        for (String line : occLines) {
            String slot = extractJsonString(line, "slot");
            long slotId = "S1-02".equals(slot) ? 2L : 7L;
            boolean occupied = line.contains("\"occupied\":true");
            long tMs = (long) extractJsonDouble(line, "t_ms");
            var changed = debouncer.observe(slotId, occupied);
            if (slotId == 7L && changed.isPresent() && changed.get()) {
                confirmedAtMs = tMs;
                slotFp = new VehicleFingerprint(extractEmbedding(line));
            }
        }
        assertThat(confirmedAtMs).isEqualTo(4000L);
        assertThat(slotFp).isNotNull();
        double cosine = slotFp.similarity(gateFingerprints.get("entry_01"));
        assertThat(cosine).isGreaterThan(0.95);
    }

    private static String extractJsonString(String json, String key) {
        String marker = "\"" + key + "\":\"";
        int start = json.indexOf(marker);
        assertThat(start).isGreaterThanOrEqualTo(0);
        start += marker.length();
        int end = json.indexOf('"', start);
        return json.substring(start, end);
    }

    private static double extractJsonDouble(String json, String key) {
        String marker = "\"" + key + "\":";
        int start = json.indexOf(marker);
        assertThat(start).isGreaterThanOrEqualTo(0);
        start += marker.length();
        int end = start;
        while (end < json.length() && ",}".indexOf(json.charAt(end)) == -1) {
            end++;
        }
        return Double.parseDouble(json.substring(start, end).trim());
    }

    private static float[] extractEmbedding(String json) {
        int start = json.indexOf("\"embedding\":[");
        assertThat(start).isGreaterThanOrEqualTo(0);
        start += "\"embedding\":[".length();
        int end = json.indexOf(']', start);
        String[] parts = json.substring(start, end).split(",");
        float[] vec = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vec[i] = Float.parseFloat(parts[i].trim());
        }
        return vec;
    }
}
