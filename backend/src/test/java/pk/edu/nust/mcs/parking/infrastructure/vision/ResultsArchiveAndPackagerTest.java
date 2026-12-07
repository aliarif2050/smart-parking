package pk.edu.nust.mcs.parking.infrastructure.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pk.edu.nust.mcs.parking.application.replay.ScenarioClock;
import pk.edu.nust.mcs.parking.infrastructure.vision.JobPackager.JobClipDescriptor;
import pk.edu.nust.mcs.parking.infrastructure.vision.JobPackager.JobSlotDescriptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class ResultsArchiveAndPackagerTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void resultsArchiveRejectsZipSlipBackslashAndOversizedPayloads(@TempDir Path tempDir) throws IOException {
        ResultsArchive archive = new ResultsArchive(64L);

        byte[] zipSlip = singleEntryZip("../../etc/passwd", "evil".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> archive.unpack(new ByteArrayInputStream(zipSlip), tempDir.resolve("t1")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("unsafe");

        byte[] backslashSlip = singleEntryZip("..\\..\\evil.txt", "evil".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> archive.unpack(new ByteArrayInputStream(backslashSlip), tempDir.resolve("t2")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("unsafe");

        byte[] oversized = singleEntryZip("big.txt", "x".repeat(128).getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> archive.unpack(new ByteArrayInputStream(oversized), tempDir.resolve("t3")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("too large");

        byte[] valid = singleEntryZip("crops/a.jpg", "jpeg-bytes".getBytes(StandardCharsets.UTF_8));
        Path okDir = tempDir.resolve("ok");
        int count = archive.unpack(new ByteArrayInputStream(valid), okDir);
        assertThat(count).isEqualTo(1);
        assertThat(Files.readString(okDir.resolve("crops/a.jpg"))).isEqualTo("jpeg-bytes");
    }

    @Test
    void jsonLinesReaderReportsFilenameAndOneBasedLineNumber(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("plate_reads.jsonl");
        Files.writeString(file, "{\"clip\":\"entry_01\"}\n\n{not-json}\n", StandardCharsets.UTF_8);

        JsonLinesReader reader = new JsonLinesReader(objectMapper);
        assertThatThrownBy(() -> reader.read(file, JsonNode.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("plate_reads.jsonl at line 3");
    }

    @Test
    void mediaStoreBlocksTraversalOutsideJobDirectory(@TempDir Path tempDir) throws IOException {
        MediaStore mediaStore = new MediaStore(tempDir.toString());
        String stored = mediaStore.storeClip(
                "7f3c2a",
                "entry_01",
                "mp4",
                new ByteArrayInputStream("video-bytes".getBytes(StandardCharsets.UTF_8))
        );
        assertThat(stored).isEqualTo("clips/entry_01.mp4");
        assertThat(mediaStore.loadAsResource("7f3c2a", stored).exists()).isTrue();

        assertThatThrownBy(() -> mediaStore.resolveUnderJob("../other", "clips/a.mp4"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mediaStore.resolveUnderJob("7f3c2a", "../../secret.txt"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void jobPackagerWritesSchemaV1ManifestAndClipBytes(@TempDir Path tempDir) throws IOException {
        MediaStore mediaStore = new MediaStore(tempDir.toString());
        mediaStore.storeClip("job99", "entry_01", "mp4", new ByteArrayInputStream(new byte[] {1, 2, 3}));
        mediaStore.storeClip("job99", "lot_01", "mp4", new ByteArrayInputStream(new byte[] {4, 5, 6}));

        JobPackager packager = new JobPackager(objectMapper, mediaStore);
        byte[] zipBytes = packager.buildZip("job99", List.of(
                new JobClipDescriptor("entry_01", "ENTRY", "clips/entry_01.mp4", null),
                new JobClipDescriptor("lot_01", "LOT", "clips/lot_01.mp4", List.of(
                        new JobSlotDescriptor("S1-07", List.of(
                                List.of(0.1, 0.2), List.of(0.3, 0.2), List.of(0.3, 0.4), List.of(0.1, 0.4)
                        ))
                ))
        ));

        JsonNode manifest = null;
        int entryCount = 0;
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            for (ZipEntry e; (e = zin.getNextEntry()) != null; ) {
                entryCount++;
                if ("job.json".equals(e.getName())) {
                    manifest = objectMapper.readTree(zin.readAllBytes());
                }
            }
        }
        assertThat(entryCount).isEqualTo(3);
        assertThat(manifest).isNotNull();
        assertThat(manifest.get("schema_version").asInt()).isEqualTo(1);
        assertThat(manifest.get("job_id").asString("")).isEqualTo("job99");
        assertThat(manifest.get("clips").get(0).has("slots")).isFalse();
        assertThat(manifest.get("clips").get(1).get("slots").get(0).get("slot").asString("")).isEqualTo("S1-07");
    }

    @Test
    void scenarioClockIsolatesBoundThreadAndAdvancesMonotonically() {
        Clock delegating = ScenarioClock.delegatingSystemUtcClock();
        Instant t0 = Instant.parse("2026-04-12T11:30:00Z");
        Instant t1 = Instant.parse("2026-04-12T13:30:00Z");
        ScenarioClock sc = new ScenarioClock(t0);

        Instant liveBefore = delegating.instant();
        assertThat(liveBefore).isAfter(Instant.parse("2026-06-01T00:00:00Z"));

        try (ScenarioClock.Scope ignored = ScenarioClock.bindCurrentThread(sc)) {
            assertThat(delegating.instant()).isEqualTo(t0);
            sc.advanceTo(t1);
            assertThat(delegating.instant()).isEqualTo(t1);
            sc.advanceTo(t0);
            assertThat(delegating.instant()).isEqualTo(t1);
            sc.resetTo(t0);
            assertThat(delegating.instant()).isEqualTo(t0);
        }

        assertThat(delegating.instant()).isAfter(Instant.parse("2026-06-01T00:00:00Z"));
    }

    private static byte[] singleEntryZip(String entryName, byte[] payload) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(payload);
            zip.closeEntry();
        }
        return out.toByteArray();
    }
}
