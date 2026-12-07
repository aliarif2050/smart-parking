package pk.edu.nust.mcs.parking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import pk.edu.nust.mcs.parking.application.replay.ReplayEngine;
import pk.edu.nust.mcs.parking.application.replay.ReplayEngine.ReplayRunView;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ClipSlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.OccupancyReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunEntity.State;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobRepository;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class M6VisionMediaAndSpaTest {

    @TempDir
    static Path tempMediaRoot;

    @DynamicPropertySource
    static void registerMediaRoot(DynamicPropertyRegistry registry) {
        registry.add("parking.media.root", () -> tempMediaRoot.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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
    private ReceiptRepository receipts;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private DecisionEventRepository decisionEvents;

    @Autowired
    private BookingRepository bookings;

    @Autowired
    private ReplayEngine replayEngine;

    @Autowired
    private DemoDataSeeder demoDataSeeder;

    @AfterEach
    void cleanup() {
        replayRuns.findAll().forEach(run -> {
            try {
                ReplayRunView view = replayEngine.getRun(run.getId());
                if (view.state() == State.RUNNING || view.state() == State.PAUSED) {
                    replayEngine.stop(run.getId());
                }
            } catch (RuntimeException ignored) {
                // ignore completed runs
            }
        });
        receipts.deleteAllInBatch();
        payments.deleteAllInBatch();
        decisionEvents.deleteAllInBatch();
        alerts.deleteAllInBatch();
        plateReads.deleteAllInBatch();
        fingerprints.deleteAllInBatch();
        occupancyReads.deleteAllInBatch();
        clipSlots.deleteAllInBatch();
        sessions.deleteAllInBatch();
        bookings.deleteAllInBatch();
        replayRuns.deleteAllInBatch();
        visionClips.deleteAllInBatch();
        visionJobs.deleteAllInBatch();
        demoDataSeeder.resetDemoData();
    }

    @Test
    void visionWorkflowMediaAuthorizationRangeAndClassicUi_TC41() throws Exception {
        UserPrincipal driver = principal("driver@smartparking.local");
        UserPrincipal guard = principal("guard@smartparking.local");
        UserPrincipal admin = principal("admin@smartparking.local");

        // RBAC: DRIVER and GUARD denied Vision & Replay APIs and /classic/vision
        mockMvc.perform(get("/api/vision/jobs").with(user(guard)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/classic/vision").with(user(driver)))
                .andExpect(status().isForbidden());

        // Create job -> 201
        MvcResult jobResult = mockMvc.perform(post("/api/vision/jobs")
                        .with(csrf())
                        .with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lotId\":1,\"jobKey\":\"7f3c2a\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn();
        long jobId = objectMapper.readTree(jobResult.getResponse().getContentAsString()).get("id").asLong();

        // Starting replay before READY -> 409 Conflict
        mockMvc.perform(post("/api/replay-runs")
                        .with(csrf())
                        .with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobId\":" + jobId + ",\"speed\":1.0}"))
                .andExpect(status().isConflict());

        byte[] videoBytes = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".getBytes(StandardCharsets.UTF_8);
        uploadClip(admin, jobId, "entry_01", "ENTRY", "2026-04-12T09:00:00Z", videoBytes);
        uploadClip(admin, jobId, "lot_01", "LOT", "2026-04-12T09:01:00Z", videoBytes);
        uploadClip(admin, jobId, "exit_01", "EXIT", "2026-04-12T09:30:00Z", videoBytes);

        // Calibrate slot polygons
        mockMvc.perform(put("/api/vision/jobs/" + jobId + "/clips/lot_01/slots")
                        .with(csrf())
                        .with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slots": [
                                    {"slot":"S1-02","polygon":[[0.42,0.45],[0.68,0.45],[0.68,0.72],[0.42,0.72]]},
                                    {"slot":"S1-07","polygon":[[0.10,0.45],[0.38,0.45],[0.38,0.72],[0.10,0.72]]}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slot").value("S1-02"))
                .andExpect(jsonPath("$[1].slot").value("S1-07"));

        // Export package zip -> 200 application/zip & EXPORTED status
        mockMvc.perform(get("/api/vision/jobs/" + jobId + "/package").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/zip"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        org.hamcrest.Matchers.containsString("job_7f3c2a.zip")));

        // Import canonical results zip -> 200 READY
        Path sampleDir = Path.of("..", "docs", "contracts", "sample_results").normalize();
        MockMultipartFile resultsFile = new MockMultipartFile(
                "file", "results_7f3c2a.zip", "application/zip", zipSample(sampleDir));
        mockMvc.perform(multipart("/api/vision/jobs/" + jobId + "/results")
                        .file(resultsFile)
                        .with(csrf())
                        .with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.counts.plateReads").value(5));

        // TC-41: /media/{jobKey}/** security + HTTP Byte-Range support
        mockMvc.perform(get("/media/7f3c2a/clips/entry_01.mp4"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/media/7f3c2a/clips/entry_01.mp4").with(user(driver)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/media/7f3c2a/clips/entry_01.mp4").with(user(guard)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(content().bytes(videoBytes));

        byte[] partial = mockMvc.perform(get("/media/7f3c2a/clips/entry_01.mp4")
                        .with(user(admin))
                        .header(HttpHeaders.RANGE, "bytes=0-15"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-15/" + videoBytes.length))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        assertThat(partial).isEqualTo("0123456789ABCDEF".getBytes(StandardCharsets.UTF_8));

        // Start & stop replay run via REST
        MvcResult startRes = mockMvc.perform(post("/api/replay-runs")
                        .with(csrf())
                        .with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobId\":" + jobId + ",\"speed\":1.0}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("RUNNING"))
                .andReturn();
        JsonNode runNode = objectMapper.readTree(startRes.getResponse().getContentAsString());
        long runId = runNode.get("id").asLong();

        mockMvc.perform(post("/api/replay-runs/" + runId + "/stop")
                        .with(csrf())
                        .with(user(admin)))
                .andExpect(status().isOk());

        // Classic Java UI /classic/vision renders clean HTML for ADMIN
        mockMvc.perform(get("/classic/vision").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("7f3c2a")));
    }

    @Test
    void spaForwardControllerRoutesToIndexHtmlWithoutHijackingApi() throws Exception {
        mockMvc.perform(get("/vision"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
        mockMvc.perform(get("/monitor/1"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
    }

    private void uploadClip(
            UserPrincipal admin,
            long jobId,
            String clipKey,
            String kind,
            String scenarioStart,
            byte[] bytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", clipKey + ".mp4", "video/mp4", bytes);
        mockMvc.perform(multipart("/api/vision/jobs/" + jobId + "/clips")
                        .file(file)
                        .param("clipKey", clipKey)
                        .param("kind", kind)
                        .param("scenarioStart", scenarioStart)
                        .with(csrf())
                        .with(user(admin)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.clipKey").value(clipKey))
                .andExpect(jsonPath("$.previewUrl").value("/media/7f3c2a/clips/" + clipKey + ".mp4"));
    }

    private UserPrincipal principal(String email) {
        UserEntity e = users.findByEmailIgnoreCase(email).orElseThrow();
        return new UserPrincipal(e.getId(), e.getFullName(), e.getEmail(), e.getPasswordHash(), e.getRole(), e.isEnabled());
    }

    private static byte[] zipSample(Path sampleDir) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String f : List.of("manifest.json", "plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl")) {
                zip.putNextEntry(new ZipEntry(f));
                zip.write(Files.readAllBytes(sampleDir.resolve(f)));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
