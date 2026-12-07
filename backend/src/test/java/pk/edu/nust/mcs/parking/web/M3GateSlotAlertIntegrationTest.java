package pk.edu.nust.mcs.parking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.infrastructure.inference.SimulatedPlateRecognizer;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;
import pk.edu.nust.mcs.parking.infrastructure.security.StompSubscriptionSecurityInterceptor;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class M3GateSlotAlertIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SimulatedPlateRecognizer simulatedPlateRecognizer;

    @Autowired
    private StompSubscriptionSecurityInterceptor stompInterceptor;

    @Autowired
    private UserRepository users;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private BookingRepository bookings;

    @Autowired
    private ParkingSessionRepository sessions;

    @Autowired
    private PlateReadRepository plateReads;

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private DecisionEventRepository decisionEvents;

    @Autowired
    private VehicleFingerprintRepository fingerprints;

    @Autowired
    private FlaggedPlateRepository flaggedPlates;

    @Autowired
    private TransactionTemplate tx;

    private UserPrincipal guard() {
        UserEntity entity = users.findByEmailIgnoreCase("guard@smartparking.local").orElseThrow();
        return new UserPrincipal(entity.getId(), entity.getFullName(), entity.getEmail(),
                entity.getPasswordHash(), entity.getRole(), entity.isEnabled());
    }

    private UserPrincipal admin() {
        UserEntity entity = users.findByEmailIgnoreCase("admin@smartparking.local").orElseThrow();
        return new UserPrincipal(entity.getId(), entity.getFullName(), entity.getEmail(),
                entity.getPasswordHash(), entity.getRole(), entity.isEnabled());
    }

    private UserPrincipal driver() {
        UserEntity entity = users.findByEmailIgnoreCase("driver@smartparking.local").orElseThrow();
        return new UserPrincipal(entity.getId(), entity.getFullName(), entity.getEmail(),
                entity.getPasswordHash(), entity.getRole(), entity.isEnabled());
    }

    @AfterEach
    void resetState() {
        simulatedPlateRecognizer.setSimulateTimeout(false);
        simulatedPlateRecognizer.resetScript();
        tx.executeWithoutResult(status -> {
            alerts.deleteAll();
            decisionEvents.deleteAll();
            plateReads.deleteAll();
            fingerprints.deleteAll();
            sessions.deleteAll();
            bookings.deleteAll();
            for (long lotId = 1; lotId <= 3; lotId++) {
                for (SlotEntity s : slots.findWithSectionByLotId(lotId)) {
                    s.setStatus(SlotStatus.FREE);
                    slots.save(s);
                }
            }
        });
    }

    @Test
    void demoDataSeederSeedsFlaggedPlateAndPublicLotEndpointsHidePii() throws Exception {
        assertThat(flaggedPlates.findByPlateAndActiveTrue(DemoDataSeeder.DEMO_FLAGGED_PLATE)).isPresent();

        mockMvc.perform(get("/api/lots"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].name").value("Saddar"))
                .andExpect(jsonPath("$[0].freeSlots").value(40));

        String availabilityBody = mockMvc.perform(get("/api/lots/1/availability"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lotId").value(1))
                .andExpect(jsonPath("$.slots.length()").value(40))
                .andReturn().getResponse().getContentAsString();

        assertThat(availabilityBody).doesNotContain("ticketCode").doesNotContain("plate\":");
    }

    @Test
    void entryLowConfidenceAcceptedFlaggedAndTimeoutFlows_TC01_TC02_TC03_TC04_TC08_TC23() throws Exception {
        UserPrincipal guard = guard();

        // TC-02: 0.79 rejected -> MANUAL_REQUIRED + MISREAD_PLATE alert + Why? explanation
        MvcResult lowRes = mockMvc.perform(multipart("/api/gates/1/entry")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "A8?-12")
                        .param("simulatedConfidence", "0.79"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("MANUAL_REQUIRED"))
                .andExpect(jsonPath("$.session").doesNotExist())
                .andExpect(jsonPath("$.alertId").isNumber())
                .andReturn();
        long misreadEventId = objectMapper.readTree(lowRes.getResponse().getContentAsString()).path("eventId").asLong();

        mockMvc.perform(get("/api/events/{id}/explanation", misreadEventId).with(user(guard)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventType").value("ENTRY_MANUAL_REQUIRED"))
                .andExpect(jsonPath("$.plateVoting.accepted").value(false));

        // TC-01: abc-123 @ 0.95 -> ACCEPTED, ABC123, S1-01
        mockMvc.perform(multipart("/api/gates/1/entry")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "abc-123")
                        .param("simulatedConfidence", "0.95"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ACCEPTED"))
                .andExpect(jsonPath("$.normalisedPlate").value("ABC123"))
                .andExpect(jsonPath("$.session.assignedSlotLabel").value("S1-01"));

        // TC-04: duplicate active session -> 409 Conflict ProblemDetail
        mockMvc.perform(multipart("/api/gates/1/entry")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "ABC123")
                        .param("simulatedConfidence", "0.96"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"));

        // TC-03: exact boundary 0.80 -> ACCEPTED
        mockMvc.perform(multipart("/api/gates/1/entry")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "LEA-1234")
                        .param("simulatedConfidence", "0.80"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ACCEPTED"))
                .andExpect(jsonPath("$.normalisedPlate").value("LEA1234"));

        // TC-23: flagged plate BAD999 -> HIGH alert raised
        mockMvc.perform(post("/api/gates/1/entry/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"plate":"bad-999","issueTicket":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.plate").value("BAD999"));

        mockMvc.perform(get("/api/alerts?lotId=1&type=FLAGGED_PLATE&acknowledged=false").with(user(guard)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].severity").value("HIGH"));

        // TC-08: recognizer timeout -> 503 ProblemDetail and manual QR fallback still works
        simulatedPlateRecognizer.setSimulateTimeout(true);
        mockMvc.perform(multipart("/api/gates/1/entry")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "XYZ-777"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Service Unavailable"));
        simulatedPlateRecognizer.setSimulateTimeout(false);

        MvcResult qrRes = mockMvc.perform(post("/api/gates/1/entry/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"plate":null,"issueTicket":true}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ticketCode").isString())
                .andReturn();
        String ticketCode = objectMapper.readTree(qrRes.getResponse().getContentAsString()).path("ticketCode").asString();

        mockMvc.perform(get("/api/gates/tickets/{code}/qr.png", ticketCode).with(user(guard)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
    }

    @Test
    void bookedPlateChecksInToBookedSlot_TC16_AndFuzzyAndAmbiguousExitsWork_TC05_TC06_TC07() throws Exception {
        UserPrincipal guard = guard();
        UserPrincipal driver = driver();

        SlotEntity slot7 = slots.findWithSectionByLotId(1L).stream()
                .filter(s -> s.label().equals("S1-07"))
                .findFirst().orElseThrow();
        Instant now = Instant.now();
        tx.executeWithoutResult(status -> bookings.save(new BookingEntity(
                driver.getId(), slot7, "BOK111", now.minusSeconds(300), now.plusSeconds(3300),
                BookingStatus.CONFIRMED, now.minusSeconds(600)
        )));

        // TC-16: booked plate gets booked slot S1-07 instead of nearest S1-01
        mockMvc.perform(post("/api/gates/1/entry/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"plate":"BOK-111","issueTicket":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignedSlotLabel").value("S1-07"))
                .andExpect(jsonPath("$.bookingId").isNumber());

        // TC-05: enter ABC123, exit with ABC128 -> fuzzy match
        MvcResult s1Res = mockMvc.perform(post("/api/gates/1/entry/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"plate":"ABC123","issueTicket":false}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String ticket1 = objectMapper.readTree(s1Res.getResponse().getContentAsString()).path("ticketCode").asString();

        mockMvc.perform(multipart("/api/gates/1/exit")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "ABC-128")
                        .param("simulatedConfidence", "0.92"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchType").value("FUZZY"))
                .andExpect(jsonPath("$.session.plate").value("ABC123"))
                .andExpect(jsonPath("$.session.status").value("CLOSED"))
                .andExpect(jsonPath("$.session.barrierOpen").value(true));

        // TC-06: enter ABC123 & ABC127 -> exit ABC128 returns AMBIGUOUS
        mockMvc.perform(post("/api/gates/1/entry/manual").with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"plate\":\"ABC123\",\"issueTicket\":false}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/gates/1/entry/manual").with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"plate\":\"ABC127\",\"issueTicket\":false}"))
                .andExpect(status().isCreated());

        mockMvc.perform(multipart("/api/gates/1/exit")
                        .with(csrf()).with(user(guard))
                        .param("simulatedPlate", "ABC-128")
                        .param("simulatedConfidence", "0.91"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("AMBIGUOUS"))
                .andExpect(jsonPath("$.candidates.length()").value(2));

        // TC-07: manual exit by QR ticket code on BOK111
        MvcResult bokSessionRes = mockMvc.perform(get("/api/lots/1/slots").with(user(guard)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(bokSessionRes.getResponse().getContentAsString());
        String bokTicket = root.path("sections").get(0).path("slots").get(6).path("activeSession").path("ticketCode").asString();
        assertThat(bokTicket).startsWith("TKT-1-");
        assertThat(ticket1).isNotBlank();

        mockMvc.perform(post("/api/gates/1/exit/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketCode\":\"" + bokTicket + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plate").value("BOK111"))
                .andExpect(jsonPath("$.barrierOpen").value(true));
    }

    @Test
    void observationsDebounceWrongSlotReidAndManualRelocationWork_TC11_TC12_TC13() throws Exception {
        UserPrincipal guard = guard();
        UserPrincipal admin = admin();

        List<SlotEntity> lotSlots = slots.findWithSectionByLotId(2L);
        long slot1Id = lotSlots.get(0).getId();
        long slot2Id = lotSlots.get(1).getId();
        long slot5Id = lotSlots.get(4).getId();

        // Enter 1 car assigned to S1-01
        MvcResult entry1 = mockMvc.perform(post("/api/gates/2/entry/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plate\":\"ISB101\",\"issueTicket\":false}"))
                .andExpect(status().isCreated())
                .andReturn();
        long session1Id = objectMapper.readTree(entry1.getResponse().getContentAsString()).path("id").asLong();

        // TC-11 flicker on slot 2: occupied, free, occupied -> no state change
        mockMvc.perform(post("/api/slots/{id}/observations", slot2Id).with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"occupied\":true,\"coverage\":0.85}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stateChanged").value(false));
        mockMvc.perform(post("/api/slots/{id}/observations", slot2Id).with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"occupied\":false,\"coverage\":0.10}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stateChanged").value(false));
        mockMvc.perform(post("/api/slots/{id}/observations", slot2Id).with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"occupied\":true,\"coverage\":0.85}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stateChanged").value(false));

        // TC-12: 2 more occupied observations confirm S1-02 occupied -> auto-remap session1 & free S1-01
        mockMvc.perform(post("/api/slots/{id}/observations", slot2Id).with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"occupied\":true,\"coverage\":0.88}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stateChanged").value(false));
        MvcResult remapRes = mockMvc.perform(post("/api/slots/{id}/observations", slot2Id).with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"occupied\":true,\"coverage\":0.90}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stateChanged").value(true))
                .andExpect(jsonPath("$.resolution").value("REMAPPED_WRONG_SLOT"))
                .andExpect(jsonPath("$.sessionId").value(session1Id))
                .andReturn();
        long alertId = objectMapper.readTree(remapRes.getResponse().getContentAsString()).path("alertId").asLong();

        mockMvc.perform(post("/api/alerts/{id}/ack", alertId).with(csrf()).with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acknowledgedAt").isString());

        // TC-13: 2 unparked sessions with look-alike fingerprints -> GUARD_DECISION_REQUIRED -> manual relocate
        MvcResult sA = mockMvc.perform(post("/api/gates/2/entry/manual").with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"plate\":\"ISB201\",\"issueTicket\":false}"))
                .andExpect(status().isCreated()).andReturn();
        MvcResult sB = mockMvc.perform(post("/api/gates/2/entry/manual").with(csrf()).with(user(guard))
                .contentType(MediaType.APPLICATION_JSON).content("{\"plate\":\"ISB202\",\"issueTicket\":false}"))
                .andExpect(status().isCreated()).andReturn();
        long sAId = objectMapper.readTree(sA.getResponse().getContentAsString()).path("id").asLong();
        long sBId = objectMapper.readTree(sB.getResponse().getContentAsString()).path("id").asLong();

        tx.executeWithoutResult(status -> {
            fingerprints.save(new VehicleFingerprintEntity(
                    sAId, null, PersistenceMapper.toBytes(new VehicleFingerprint(new float[]{1.0f, 0.0f, 0.0f})), "reid"));
            fingerprints.save(new VehicleFingerprintEntity(
                    sBId, null, PersistenceMapper.toBytes(new VehicleFingerprint(new float[]{0.99f, 0.10f, 0.0f})), "reid"));
        });

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/slots/{id}/observations", slot5Id).with(csrf()).with(user(guard))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"occupied\":true,\"coverage\":0.91,\"embedding\":[1.0,0.05,0.0]}"))
                    .andExpect(status().isOk());
        }
        MvcResult askGuardRes = mockMvc.perform(post("/api/slots/{id}/observations", slot5Id).with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"occupied\":true,\"coverage\":0.91,\"embedding\":[1.0,0.05,0.0]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolution").value("GUARD_DECISION_REQUIRED"))
                .andReturn();
        long askEventId = objectMapper.readTree(askGuardRes.getResponse().getContentAsString()).path("eventId").asLong();

        mockMvc.perform(get("/api/events/{id}/explanation", askEventId).with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reidDecision.outcome").value("ASK_GUARD"))
                .andExpect(jsonPath("$.reidDecision.candidates.length()").value(2));

        mockMvc.perform(post("/api/sessions/{id}/relocate", sAId).with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actualSlotId\":" + slot5Id + ",\"reason\":\"Guard verified\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actualSlotId").value(slot5Id));

        assertThat(slot1Id).isPositive();
    }

    @Test
    void stompSecurityAndRoleGuardsBlockDriversFromProtectedTopicsAndClassicUi() throws Exception {
        UserPrincipal driver = driver();
        UserPrincipal guard = guard();
        UserPrincipal admin = admin();

        mockMvc.perform(get("/api/lots/1/slots").with(user(driver))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/lots/1/slots").with(user(admin))).andExpect(status().isOk());
        mockMvc.perform(get("/classic/guard").with(user(driver))).andExpect(status().isForbidden());
        mockMvc.perform(get("/classic/guard").with(user(guard))).andExpect(status().isOk());
        mockMvc.perform(get("/classic/monitor").with(user(admin))).andExpect(status().isOk());
        mockMvc.perform(get("/classic/display").with(user(guard))).andExpect(status().isOk());

        // STOMP SUBSCRIBE role checks
        Message<?> driverAlertsSub = buildSubscribeMessage("/topic/alerts", driver);
        assertThatThrownBy(() -> stompInterceptor.preSend(driverAlertsSub, null))
                .isInstanceOf(AccessDeniedException.class);

        Message<?> driverSlotsSub = buildSubscribeMessage("/topic/lots/1/slots", driver);
        assertThatThrownBy(() -> stompInterceptor.preSend(driverSlotsSub, null))
                .isInstanceOf(AccessDeniedException.class);

        Message<?> guardAlertsSub = buildSubscribeMessage("/topic/alerts", guard);
        assertThat(stompInterceptor.preSend(guardAlertsSub, null)).isNotNull();

        Message<?> adminReplaySub = buildSubscribeMessage("/topic/replay/3", admin);
        assertThat(stompInterceptor.preSend(adminReplaySub, null)).isNotNull();
    }

    private static Message<?> buildSubscribeMessage(String destination, UserPrincipal principal) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setUser(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
