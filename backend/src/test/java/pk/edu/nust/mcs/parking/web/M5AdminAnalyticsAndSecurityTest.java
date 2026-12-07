package pk.edu.nust.mcs.parking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import pk.edu.nust.mcs.parking.application.AlertService;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class M5AdminAnalyticsAndSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

    @Autowired
    private ParkingSessionRepository sessions;

    @Autowired
    private AlertService alertService;

    @Autowired
    private DemoDataSeeder demoDataSeeder;

    private UserPrincipal driver() {
        UserEntity e = users.findByEmailIgnoreCase("driver@smartparking.local").orElseThrow();
        return new UserPrincipal(e.getId(), e.getFullName(), e.getEmail(), e.getPasswordHash(), e.getRole(), e.isEnabled());
    }

    private UserPrincipal guard() {
        UserEntity e = users.findByEmailIgnoreCase("guard@smartparking.local").orElseThrow();
        return new UserPrincipal(e.getId(), e.getFullName(), e.getEmail(), e.getPasswordHash(), e.getRole(), e.isEnabled());
    }

    private UserPrincipal admin() {
        UserEntity e = users.findByEmailIgnoreCase("admin@smartparking.local").orElseThrow();
        return new UserPrincipal(e.getId(), e.getFullName(), e.getEmail(), e.getPasswordHash(), e.getRole(), e.isEnabled());
    }

    @AfterEach
    void resetDemo() {
        demoDataSeeder.resetDemoData();
    }

    @Test
    void adminSecurityMatrixBlocksAnonymousDriverAndGuard_TC27() throws Exception {
        UserPrincipal driver = driver();
        UserPrincipal guard = guard();
        UserPrincipal admin = admin();

        List<String> adminGetPaths = List.of(
                "/api/admin/analytics/heatmap?lotId=1",
                "/api/admin/analytics/utilisation?lotId=1",
                "/api/admin/analytics/dwell?lotId=1",
                "/api/admin/analytics/revenue?lotId=1",
                "/api/admin/analytics/repeat?lotId=1",
                "/api/admin/analytics/forecast?lotId=1",
                "/api/admin/reports/sessions.csv?lotId=1",
                "/api/admin/lots",
                "/api/admin/sections?lotId=1",
                "/api/admin/slots?lotId=1",
                "/api/admin/tariffs?lotId=1",
                "/api/admin/users",
                "/api/admin/flagged-plates"
        );

        for (String path : adminGetPaths) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(path).with(user(driver))).andExpect(status().isForbidden());
            mockMvc.perform(get(path).with(user(guard))).andExpect(status().isForbidden());
            mockMvc.perform(get(path).with(user(admin))).andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/demo/reset").with(csrf()).with(user(driver))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/demo/reset").with(csrf()).with(user(guard))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/demo/reset").with(csrf()).with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reset").value(true));

        mockMvc.perform(get("/classic/admin").with(user(driver))).andExpect(status().isForbidden());
        mockMvc.perform(get("/classic/admin").with(user(guard))).andExpect(status().isForbidden());
        mockMvc.perform(get("/classic/admin").with(user(admin))).andExpect(status().isOk());
    }

    @Test
    void analyticsEndpointsReflectSeededHistoryAndCsvNeutralizesFormulas_TC25_TC26() throws Exception {
        UserPrincipal admin = admin();

        mockMvc.perform(get("/api/admin/analytics/heatmap?lotId=1").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timezone").value("Asia/Karachi"))
                .andExpect(jsonPath("$.simulatedHistory").value(true))
                .andExpect(jsonPath("$.cells.length()").value(168));

        mockMvc.perform(get("/api/admin/analytics/utilisation?lotId=1").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections.length()").value(4));

        mockMvc.perform(get("/api/admin/analytics/dwell?lotId=1").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionCount").isNumber())
                .andExpect(jsonPath("$.avgDwellMinutes").isNumber());

        mockMvc.perform(get("/api/admin/analytics/revenue?lotId=1&days=60").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRevenuePaisa").isNumber())
                .andExpect(jsonPath("$.daily").isArray());

        mockMvc.perform(get("/api/admin/analytics/repeat?lotId=1").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repeatPlates").isNumber())
                .andExpect(jsonPath("$.topVisitors").isArray());

        mockMvc.perform(get("/api/admin/analytics/forecast?lotId=1&horizonHours=12").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("WeightedWeekdayHourMean8W"))
                .andExpect(jsonPath("$.points.length()").value(12));

        // Insert one active session with formula-injection payload & verify TC-26 CSV protection
        sessions.save(new ParkingSessionEntity(
                1L, "=1+1", "TKT-CSV-INJ", 1L, null, null,
                Instant.now().minus(14, ChronoUnit.HOURS), null, null,
                SessionStatus.ACTIVE, null, "SIMULATED", null
        ));

        String csv = mockMvc.perform(get("/api/admin/reports/sessions.csv?lotId=1").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"sessions.csv\""))
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("session_id,lot_name,plate,ticket_code");
        assertThat(csv).contains("'=1+1");

        // Overstay detection raises OVERSTAY alert on >12h active session
        assertThat(alertService.checkOverstays()).isEqualTo(1);
    }

    @Test
    void adminCrudEndpointsManageSlotsTariffsUsersAndFlaggedPlates() throws Exception {
        UserPrincipal admin = admin();

        // Flagged plate CRUD with normalization
        MvcResult flaggedRes = mockMvc.perform(post("/api/admin/flagged-plates")
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plate\":\"tst-777\",\"reason\":\"Test watchlist\",\"active\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.plate").value("TST777"))
                .andReturn();
        long flaggedId = objectMapper.readTree(flaggedRes.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(patch("/api/admin/flagged-plates/{id}", flaggedId)
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(delete("/api/admin/flagged-plates/{id}", flaggedId)
                        .with(csrf()).with(user(admin)))
                .andExpect(status().isNoContent());

        // User creation hashes password and never exposes passwordHash
        MvcResult userRes = mockMvc.perform(post("/api/admin/users")
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Staff Guard\",\"email\":\"staff.guard@test.local\",\"password\":\"Password123!\",\"role\":\"GUARD\",\"enabled\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();
        long newUserId = objectMapper.readTree(userRes.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(patch("/api/admin/users/{id}", newUserId)
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        // Slot status toggle OUT_OF_SERVICE -> FREE
        mockMvc.perform(patch("/api/admin/slots/1")
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OUT_OF_SERVICE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"));

        mockMvc.perform(patch("/api/admin/slots/1")
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"FREE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FREE"));

        // Lot + Tariff update
        mockMvc.perform(put("/api/admin/lots/1")
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Saddar\",\"address\":\"Bank Road, Saddar, Rawalpindi\",\"latitude\":33.5973,\"longitude\":73.0515,\"plateFormat\":\"PAKISTAN\",\"active\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/admin/tariffs/1")
                        .with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lotId\":1,\"type\":\"PEAK\",\"ratePaisa\":5000,\"peakRatePaisa\":8000,\"peakStart\":\"17:00:00\",\"peakEnd\":\"21:00:00\",\"graceMinutes\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PEAK"));
    }
}
