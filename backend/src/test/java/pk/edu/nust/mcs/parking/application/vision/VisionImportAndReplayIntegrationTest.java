package pk.edu.nust.mcs.parking.application.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pk.edu.nust.mcs.parking.application.BillingService;
import pk.edu.nust.mcs.parking.application.EntryService;
import pk.edu.nust.mcs.parking.application.SlotService;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.PaymentMethod;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.SimulatedOutcome;
import pk.edu.nust.mcs.parking.application.replay.ReplayEngine;
import pk.edu.nust.mcs.parking.application.replay.ReplayEngine.ReplayRunView;
import pk.edu.nust.mcs.parking.application.vision.VisionImportService.ImportResult;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.SlotPolygonInput;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.VisionJobView;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ClipSlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.OccupancyReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunEntity.State;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity.ClipKind;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity.Status;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("demo")
class VisionImportAndReplayIntegrationTest {

    @TempDir
    static Path tempMediaRoot;

    @DynamicPropertySource
    static void registerMediaRoot(DynamicPropertyRegistry registry) {
        registry.add("parking.media.root", () -> tempMediaRoot.toString());
    }

    @Autowired
    private VisionJobService jobService;

    @Autowired
    private VisionImportService importService;

    @Autowired
    private ReplayEngine replayEngine;

    @Autowired
    private EntryService entryService;

    @Autowired
    private BillingService billingService;

    @Autowired
    private SlotService slotService;

    @Autowired
    private UserRepository users;

    @Autowired
    private VisionJobRepository visionJobs;

    @Autowired
    private VisionClipRepository visionClips;

    @Autowired
    private ClipSlotRepository clipSlots;

    @Autowired
    private OccupancyReadRepository occupancyReads;

    @Autowired
    private ReplayRunRepository replayRuns;

    @Autowired
    private PlateReadRepository plateReads;

    @Autowired
    private VehicleFingerprintRepository fingerprints;

    @Autowired
    private ParkingSessionRepository sessions;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private ReceiptRepository receipts;

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private DecisionEventRepository decisionEvents;

    @Autowired
    private BookingRepository bookings;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private DemoDataSeeder demoDataSeeder;

    @Autowired
    private ObjectMapper objectMapper;

    private final List<Long> activeRunIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (Long runId : activeRunIds) {
            try {
                ReplayRunView view = replayEngine.getRun(runId);
                if (view.state() == State.RUNNING || view.state() == State.PAUSED) {
                    replayEngine.stop(runId);
                }
            } catch (RuntimeException ignored) {
                // already stopped or deleted
            }
        }
        activeRunIds.clear();

        receipts.deleteAllInBatch();
        payments.deleteAllInBatch();
        decisionEvents.deleteAllInBatch();
        alerts.deleteAllInBatch();
        fingerprints.deleteAllInBatch();
        plateReads.deleteAllInBatch();
        occupancyReads.deleteAllInBatch();
        clipSlots.deleteAllInBatch();
        sessions.deleteAllInBatch();
        bookings.deleteAllInBatch();
        replayRuns.deleteAllInBatch();
        visionClips.deleteAllInBatch();
        visionJobs.deleteAllInBatch();

        List<Long> lotOneSlotIds = slots.findWithSectionByLotId(1L).stream().map(SlotEntity::getId).toList();
        slotService.clearDebouncersForSlots(lotOneSlotIds);
        demoDataSeeder.resetDemoData();
    }

    @Test
    void importSampleResultsIdempotencyValidationAndFullPeakTariffReplay_TC31_TC32_TC36_TC37_TC39() throws Exception {
        clearLotOneStateBeforeReplay();
        // 16:30 Asia/Karachi = 11:30Z, 16:31 = 11:31Z, 18:30 Asia/Karachi = 13:30Z
        VisionJobView job = createCanonicalSampleJob(
                "7f3c2a",
                Instant.parse("2026-04-12T11:30:00Z"),
                Instant.parse("2026-04-12T11:31:00Z"),
                Instant.parse("2026-04-12T13:30:00Z")
        );

        VisionJobService.ExportedPackage pkg = jobService.exportPackage(job.id());
        assertThat(pkg.filename()).isEqualTo("job_7f3c2a.zip");
        assertThat(jobService.getJob(job.id()).status()).isEqualTo(Status.EXPORTED);

        Path sampleDir = Path.of("..", "docs", "contracts", "sample_results").normalize();
        byte[] sampleZip = zipDirectory(sampleDir, Map.of());

        // TC-31: full manifest + SHA-256 + JSONL import -> READY
        ImportResult imported = importService.importResults(job.id(), new ByteArrayInputStream(sampleZip), sampleZip.length);
        assertThat(imported.status()).isEqualTo(Status.READY);
        assertThat(imported.idempotent()).isFalse();
        assertThat(imported.counts().plateReads()).isEqualTo(5);
        assertThat(imported.counts().fingerprints()).isEqualTo(2);
        assertThat(imported.counts().occupancy()).isEqualTo(10);
        assertThat(imported.versions()).containsEntry("reid_model", "vehicle-reid-0001");

        // TC-32: identical re-upload is idempotent with zero duplicated rows
        ImportResult repeat = importService.importResults(job.id(), new ByteArrayInputStream(sampleZip), sampleZip.length);
        assertThat(repeat.idempotent()).isTrue();
        assertThat(repeat.resultsSha256()).isEqualTo(imported.resultsSha256());
        assertThat(plateReads.count()).isEqualTo(5);
        assertThat(fingerprints.count()).isEqualTo(2);
        assertThat(occupancyReads.count()).isEqualTo(10);

        // TC-36 + TC-37 + TC-39: replay 16:30 entry -> S1-07 wrong-slot re-ID relocation -> 18:30 exit (Rs 130)
        ReplayRunView started = replayEngine.start(job.id(), 500.0);
        activeRunIds.add(started.id());

        ReplayRunView finished = awaitRunCompletion(started.id(), 5_000L);
        assertThat(finished.state()).isEqualTo(State.COMPLETED);

        List<ParkingSessionEntity> runSessions = sessions.findByReplayRunIdOrderByIdAsc(started.id());
        assertThat(runSessions).hasSize(1);
        ParkingSessionEntity s = runSessions.get(0);
        assertThat(s.getPlate()).isEqualTo("ABC123"); // TC-36 PlateVoter winner
        assertThat(s.getSource()).isEqualTo("REPLAY");
        assertThat(s.getStatus()).isEqualTo(SessionStatus.AWAITING_PAYMENT);
        assertThat(s.getFeePaisa()).isEqualTo(13_000L); // TC-39 Rs 130 peak tariff
        assertThat(slotLabel(s.getAssignedSlotId())).isEqualTo("S1-01");
        assertThat(slotLabel(s.getActualSlotId())).isEqualTo("S1-07"); // TC-37 re-ID wrong-slot resolution

        // On exit, S1-07 and S1-01 must both be FREE
        assertThat(slotStatus(s.getAssignedSlotId())).isEqualTo(SlotStatus.FREE);
        assertThat(slotStatus(s.getActualSlotId())).isEqualTo(SlotStatus.FREE);
    }

    @Test
    void rejectsZipSlipChecksumTamperBadSchemaAndMismatchedJobId_TC33_TC34_TC35() throws Exception {
        VisionJobView job = createCanonicalSampleJob(
                "7f3c2a",
                Instant.parse("2026-04-12T09:00:00Z"),
                Instant.parse("2026-04-12T09:01:00Z"),
                Instant.parse("2026-04-12T09:30:00Z")
        );
        Path sampleDir = Path.of("..", "docs", "contracts", "sample_results").normalize();

        // Concave bowtie polygon must be rejected before export
        assertThatThrownBy(() -> jobService.saveClipSlots(job.id(), "lot_01", List.of(
                new SlotPolygonInput("S1-07", List.of(
                        List.of(0.1, 0.1), List.of(0.5, 0.5), List.of(0.9, 0.1), List.of(0.5, 0.9)
                ))
        ))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("convex");

        // TC-33: zip slip entry rejected & marks job FAILED
        byte[] evilZip = zipWithExtraEntry(sampleDir, "../../evil.txt", "pwned");
        assertThatThrownBy(() -> importService.importResults(job.id(), new ByteArrayInputStream(evilZip), evilZip.length))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(visionJobs.findById(job.id()).orElseThrow().getStatus()).isEqualTo(Status.FAILED);

        // TC-34: tamper plate_reads.jsonl without updating manifest -> names offending file
        String tamperedPlateReads = Files.readString(sampleDir.resolve("plate_reads.jsonl"))
                .replace("ABC-123", "XYZ-999");
        byte[] badHashZip = zipDirectory(sampleDir, Map.of("plate_reads.jsonl", tamperedPlateReads));
        assertThatThrownBy(() -> importService.importResults(job.id(), new ByteArrayInputStream(badHashZip), badHashZip.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("plate_reads.jsonl");
        VisionJobEntity afterHashFail = visionJobs.findById(job.id()).orElseThrow();
        assertThat(afterHashFail.getStatus()).isEqualTo(Status.FAILED);
        assertThat(afterHashFail.getFailureReason()).contains("plate_reads.jsonl");

        // TC-35a: bad schema_version -> 400 IllegalArgumentException
        String badSchemaManifest = Files.readString(sampleDir.resolve("manifest.json"))
                .replace("\"schema_version\": 1", "\"schema_version\": 2");
        byte[] badSchemaZip = zipDirectory(sampleDir, Map.of("manifest.json", badSchemaManifest));
        assertThatThrownBy(() -> importService.importResults(job.id(), new ByteArrayInputStream(badSchemaZip), badSchemaZip.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("schema_version");

        // TC-35b: mismatched job_id -> 409 IllegalTransitionException
        String wrongJobManifest = Files.readString(sampleDir.resolve("manifest.json"))
                .replace("\"job_id\": \"7f3c2a\"", "\"job_id\": \"other99\"");
        byte[] wrongJobZip = zipDirectory(sampleDir, Map.of("manifest.json", wrongJobManifest));
        assertThatThrownBy(() -> importService.importResults(job.id(), new ByteArrayInputStream(wrongJobZip), wrongJobZip.length))
                .isInstanceOf(IllegalTransitionException.class)
                .hasMessageContaining("other99");
    }

    @Test
    void lookAlikeWaitingVehiclesTriggerRelocationAmbiguousAlert_TC38() throws Exception {
        clearLotOneStateBeforeReplay();
        VisionJobView job = jobService.createJob(1L, "reid_ambig", adminUser().getId());
        jobService.addClip(job.id(), "entry_a", ClipKind.ENTRY, Instant.parse("2026-04-12T08:00:00Z"),
                "ea.mp4", 3, new ByteArrayInputStream(new byte[] {1, 2, 3}));
        jobService.addClip(job.id(), "entry_b", ClipKind.ENTRY, Instant.parse("2026-04-12T08:01:00Z"),
                "eb.mp4", 3, new ByteArrayInputStream(new byte[] {1, 2, 3}));
        jobService.addClip(job.id(), "lot_01", ClipKind.LOT, Instant.parse("2026-04-12T08:02:00Z"),
                "lot.mp4", 3, new ByteArrayInputStream(new byte[] {1, 2, 3}));

        double[] vecA = unitVec(1.0, 0.10, 512);
        double[] vecB = unitVec(1.0, 0.14, 512);
        double[] vecSeen = unitVec(1.0, 0.0, 512);

        String plateLines = """
                {"clip":"entry_a","t_ms":200,"raw":"AAA-101","confidence":0.95,"crop":null}
                {"clip":"entry_b","t_ms":200,"raw":"BBB-202","confidence":0.95,"crop":null}
                """;
        String fpLines = objectMapper.writeValueAsString(Map.of("clip", "entry_a", "embedding", vecA)) + "\n"
                + objectMapper.writeValueAsString(Map.of("clip", "entry_b", "embedding", vecB)) + "\n";
        String occLines = objectMapper.writeValueAsString(Map.of(
                "clip", "lot_01", "t_ms", 0, "slot", "S1-07", "occupied", true, "coverage", 0.9, "embedding", vecSeen)) + "\n"
                + objectMapper.writeValueAsString(Map.of(
                "clip", "lot_01", "t_ms", 50, "slot", "S1-07", "occupied", true, "coverage", 0.9, "embedding", vecSeen)) + "\n"
                + objectMapper.writeValueAsString(Map.of(
                "clip", "lot_01", "t_ms", 100, "slot", "S1-07", "occupied", true, "coverage", 0.9, "embedding", vecSeen)) + "\n";

        byte[] zip = buildResultsZip("reid_ambig", 2, 2, 3, plateLines, fpLines, occLines);
        ImportResult res = importService.importResults(job.id(), new ByteArrayInputStream(zip), zip.length);
        assertThat(res.status()).isEqualTo(Status.READY);

        ReplayRunView run = replayEngine.start(job.id(), 500.0);
        activeRunIds.add(run.id());
        ReplayRunView done = awaitRunCompletion(run.id(), 5_000L);
        assertThat(done.state()).isEqualTo(State.COMPLETED);

        assertThat(alerts.findAllByOrderByCreatedAtDescIdDesc())
                .anySatisfy(a -> {
                    assertThat(a.getType()).isEqualTo(AlertType.WRONG_SLOT);
                    assertThat(a.getMessage()).contains("Guard decision required").contains("alike");
                });
        List<ParkingSessionEntity> runSessions = sessions.findByReplayRunIdOrderByIdAsc(run.id());
        assertThat(runSessions).hasSize(2).allSatisfy(s -> assertThat(s.getParkedAt()).isNull());
    }

    @Test
    void pauseAndRestartReplayClearsOnlyRunRecordsAndPreservesLiveSessions_TC40() throws Exception {
        clearLotOneStateBeforeReplay();
        // Pre-existing manual live session on S1-01 must survive replay restart untouched
        var manual = entryService.enter("gate-1", PlateNumber.of("LIV999"));
        long manualSessionId = manual.session().id();
        long manualSlotId = manual.session().assignedSlotId();

        VisionJobView job = jobService.createJob(1L, "restart_case", adminUser().getId());
        jobService.addClip(job.id(), "entry_01", ClipKind.ENTRY, Instant.parse("2026-04-12T10:00:00Z"),
                "e.mp4", 3, new ByteArrayInputStream(new byte[] {1, 2, 3}));
        jobService.addClip(job.id(), "lot_01", ClipKind.LOT, Instant.parse("2026-04-12T10:01:00Z"),
                "l.mp4", 3, new ByteArrayInputStream(new byte[] {1, 2, 3}));
        jobService.addClip(job.id(), "exit_01", ClipKind.EXIT, Instant.parse("2026-04-12T10:20:00Z"),
                "x.mp4", 3, new ByteArrayInputStream(new byte[] {1, 2, 3}));

        double[] vec = unitVec(0.9, 0.2, 512);
        String plateLines = """
                {"clip":"entry_01","t_ms":0,"raw":"RPY-404","confidence":0.94,"crop":null}
                {"clip":"exit_01","t_ms":0,"raw":"RPY-404","confidence":0.95,"crop":null}
                """;
        String fpLines = objectMapper.writeValueAsString(Map.of("clip", "entry_01", "embedding", vec)) + "\n";
        StringBuilder occBuilder = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            occBuilder.append(objectMapper.writeValueAsString(Map.of(
                    "clip", "lot_01",
                    "t_ms", i * 1_000L,
                    "slot", "S1-05",
                    "occupied", true,
                    "coverage", 0.85,
                    "embedding", vec
            ))).append("\n");
        }
        byte[] zip = buildResultsZip("restart_case", 2, 1, 6, plateLines, fpLines, occBuilder.toString());
        importService.importResults(job.id(), new ByteArrayInputStream(zip), zip.length);

        // Run #1 at speed 1.0 gives several seconds during lot_01 to pause mid-run
        ReplayRunView run = replayEngine.start(job.id(), 1.0);
        activeRunIds.add(run.id());
        awaitSessionCountForRun(run.id(), 1, 4_000L);

        ReplayRunView paused = replayEngine.pause(run.id());
        assertThat(paused.state()).isEqualTo(State.PAUSED);

        ReplayRunView resumed = replayEngine.resume(run.id());
        assertThat(resumed.state()).isEqualTo(State.RUNNING);

        // Let run complete and record a payment + receipt for the replay session to verify full cleanup on restart
        ReplayRunView completed = awaitRunCompletion(run.id(), 8_000L);
        assertThat(completed.state()).isEqualTo(State.COMPLETED);
        ParkingSessionEntity exited = sessions.findByReplayRunIdOrderByIdAsc(run.id()).get(0);
        UserEntity guardEntity = users.findByEmailIgnoreCase("guard@smartparking.local").orElseThrow();
        UserPrincipal guardPrincipal = new UserPrincipal(
                guardEntity.getId(),
                guardEntity.getFullName(),
                guardEntity.getEmail(),
                guardEntity.getPasswordHash(),
                guardEntity.getRole(),
                guardEntity.isEnabled()
        );
        billingService.processPayment(
                exited.getId(), guardPrincipal, PaymentMethod.CASH_GUARD, SimulatedOutcome.APPROVE, "replay-pay-" + run.id());
        assertThat(payments.findBySessionIdIn(List.of(exited.getId()))).hasSize(1);
        assertThat(receipts.count()).isGreaterThanOrEqualTo(1);

        // Restart run: must purge previous replay sessions/payments/receipts & keep manual LIV999 untouched
        ReplayRunView restarted = replayEngine.restart(run.id());
        assertThat(restarted.state()).isEqualTo(State.RUNNING);
        assertThat(payments.findBySessionIdIn(List.of(exited.getId()))).isEmpty();
        assertThat(sessions.findById(manualSessionId)).isPresent();
        assertThat(slotStatus(manualSlotId)).isEqualTo(SlotStatus.RESERVED);

        ReplayRunView secondFinish = awaitRunCompletion(run.id(), 8_000L);
        assertThat(secondFinish.state()).isEqualTo(State.COMPLETED);

        List<ParkingSessionEntity> afterRestart = sessions.findByReplayRunIdOrderByIdAsc(run.id());
        assertThat(afterRestart).hasSize(1);
        assertThat(afterRestart.get(0).getId()).isNotEqualTo(exited.getId());
        assertThat(sessions.findById(manualSessionId)).isPresent();
    }

    private VisionJobView createCanonicalSampleJob(
            String jobKey,
            Instant entryStart,
            Instant lotStart,
            Instant exitStart) {
        VisionJobView job = jobService.createJob(1L, jobKey, adminUser().getId());
        jobService.addClip(job.id(), "entry_01", ClipKind.ENTRY, entryStart,
                "entry_01.mp4", 4, new ByteArrayInputStream(new byte[] {1, 2, 3, 4}));
        jobService.addClip(job.id(), "lot_01", ClipKind.LOT, lotStart,
                "lot_01.mp4", 4, new ByteArrayInputStream(new byte[] {5, 6, 7, 8}));
        jobService.addClip(job.id(), "exit_01", ClipKind.EXIT, exitStart,
                "exit_01.mp4", 4, new ByteArrayInputStream(new byte[] {9, 10, 11, 12}));
        jobService.saveClipSlots(job.id(), "lot_01", List.of(
                new SlotPolygonInput("S1-02", List.of(
                        List.of(0.42, 0.45), List.of(0.68, 0.45), List.of(0.68, 0.72), List.of(0.42, 0.72)
                )),
                new SlotPolygonInput("S1-07", List.of(
                        List.of(0.10, 0.45), List.of(0.38, 0.45), List.of(0.38, 0.72), List.of(0.10, 0.72)
                ))
        ));
        return jobService.getJob(job.id());
    }

    private void clearLotOneStateBeforeReplay() {
        receipts.deleteAllInBatch();
        payments.deleteAllInBatch();
        decisionEvents.deleteAllInBatch();
        alerts.deleteAllInBatch();
        fingerprints.deleteAllInBatch();
        sessions.deleteAllInBatch();
        bookings.deleteAllInBatch();
        List<SlotEntity> lotOneSlots = slots.findWithSectionByLotId(1L);
        for (SlotEntity s : lotOneSlots) {
            s.setStatus(SlotStatus.FREE);
        }
        slots.saveAll(lotOneSlots);
        slotService.clearDebouncersForSlots(lotOneSlots.stream().map(SlotEntity::getId).toList());
    }

    private ReplayRunView awaitRunCompletion(long runId, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            ReplayRunView view = replayEngine.getRun(runId);
            if (view.state() == State.COMPLETED || view.state() == State.STOPPED) {
                return view;
            }
            Thread.sleep(40L);
        }
        return replayEngine.getRun(runId);
    }

    private void awaitSessionCountForRun(long runId, int expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (sessions.findByReplayRunIdOrderByIdAsc(runId).size() >= expected) {
                return;
            }
            Thread.sleep(30L);
        }
    }

    private UserEntity adminUser() {
        return users.findByEmailIgnoreCase("admin@smartparking.local").orElseThrow();
    }

    private String slotLabel(Long slotId) {
        return slots.findWithSectionByLotId(1L).stream()
                .filter(s -> s.getId().equals(slotId))
                .findFirst()
                .map(SlotEntity::label)
                .orElseThrow();
    }

    private SlotStatus slotStatus(Long slotId) {
        return slots.findById(slotId).orElseThrow().getStatus();
    }

    private byte[] buildResultsZip(
            String jobKey,
            int plateCount,
            int fpCount,
            int occCount,
            String plateLines,
            String fpLines,
            String occLines) throws Exception {
        Map<String, String> shaMap = new LinkedHashMap<>();
        shaMap.put("fingerprints.jsonl", sha256(fpLines.getBytes(StandardCharsets.UTF_8)));
        shaMap.put("occupancy.jsonl", sha256(occLines.getBytes(StandardCharsets.UTF_8)));
        shaMap.put("plate_reads.jsonl", sha256(plateLines.getBytes(StandardCharsets.UTF_8)));

        Map<String, Object> manifest = Map.of(
                "schema_version", 1,
                "job_id", jobKey,
                "versions", Map.of("reid_model", "test-reid"),
                "counts", Map.of("plate_reads", plateCount, "fingerprints", fpCount, "occupancy", occCount),
                "sha256", shaMap
        );
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            writeZipEntry(zip, "manifest.json", objectMapper.writeValueAsBytes(manifest));
            writeZipEntry(zip, "plate_reads.jsonl", plateLines.getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zip, "fingerprints.jsonl", fpLines.getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zip, "occupancy.jsonl", occLines.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static byte[] zipDirectory(Path dir, Map<String, String> overrides) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String name : List.of("manifest.json", "plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl")) {
                byte[] bytes = overrides.containsKey(name)
                        ? overrides.get(name).getBytes(StandardCharsets.UTF_8)
                        : Files.readAllBytes(dir.resolve(name));
                writeZipEntry(zip, name, bytes);
            }
        }
        return out.toByteArray();
    }

    private static byte[] zipWithExtraEntry(Path dir, String extraName, String extraContent) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String name : List.of("manifest.json", "plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl")) {
                writeZipEntry(zip, name, Files.readAllBytes(dir.resolve(name)));
            }
            writeZipEntry(zip, extraName, extraContent.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static void writeZipEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static String sha256(byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(bytes));
    }

    private static double[] unitVec(double x, double y, int dim) {
        double norm = Math.sqrt(x * x + y * y);
        double[] out = new double[dim];
        out[0] = x / norm;
        out[1] = y / norm;
        return out;
    }
}
