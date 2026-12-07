package pk.edu.nust.mcs.parking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.application.BookingService;
import pk.edu.nust.mcs.parking.domain.booking.BookingStatus;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class M4BookingAndBillingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private UserRepository users;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private BookingRepository bookings;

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
    private TransactionTemplate tx;

    private UserPrincipal driver() {
        UserEntity entity = users.findByEmailIgnoreCase("driver@smartparking.local").orElseThrow();
        return new UserPrincipal(entity.getId(), entity.getFullName(), entity.getEmail(),
                entity.getPasswordHash(), entity.getRole(), entity.isEnabled());
    }

    private UserPrincipal guard() {
        UserEntity entity = users.findByEmailIgnoreCase("guard@smartparking.local").orElseThrow();
        return new UserPrincipal(entity.getId(), entity.getFullName(), entity.getEmail(),
                entity.getPasswordHash(), entity.getRole(), entity.isEnabled());
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> {
            receipts.deleteAll();
            payments.deleteAll();
            alerts.deleteAll();
            decisionEvents.deleteAll();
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
    void halfOpenAvailabilityOverlapAndDriverCancelIsolationWork_TC14_TC15_TC18() throws Exception {
        UserPrincipal driver = driver();
        UserPrincipal otherDriver = new UserPrincipal(999L, "Other", "other@test.local", "x", Role.DRIVER, true);

        SlotEntity slot7 = slots.findWithSectionByLotId(1L).stream()
                .filter(s -> s.label().equals("S1-07"))
                .findFirst().orElseThrow();

        Instant start1 = Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        Instant end1 = start1.plus(1, ChronoUnit.HOURS);
        Instant end2 = end1.plus(1, ChronoUnit.HOURS);

        MvcResult createdRes = mockMvc.perform(post("/api/bookings")
                        .with(csrf()).with(user(driver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slotId":%d,"plate":"ABC-123","startAt":"%s","endAt":"%s"}
                                """.formatted(slot7.getId(), start1, end1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.plate").value("ABC123"))
                .andExpect(jsonPath("$.slotLabel").value("S1-07"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andReturn();
        long bookingId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).path("id").asLong();

        // Availability excludes booked window and allows adjacent window
        mockMvc.perform(get("/api/lots/1/availability")
                        .param("startAt", start1.toString())
                        .param("endAt", end1.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots[6].bookable").value(false));

        mockMvc.perform(get("/api/lots/1/availability")
                        .param("startAt", end1.toString())
                        .param("endAt", end2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots[6].bookable").value(true));

        // TC-14: adjacent [end1, end2) succeeds
        mockMvc.perform(post("/api/bookings")
                        .with(csrf()).with(user(driver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slotId":%d,"plate":"ABC-123","startAt":"%s","endAt":"%s"}
                                """.formatted(slot7.getId(), end1, end2)))
                .andExpect(status().isCreated());

        // TC-15: overlapping window returns 409 Conflict
        mockMvc.perform(post("/api/bookings")
                        .with(csrf()).with(user(driver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slotId":%d,"plate":"XYZ-789","startAt":"%s","endAt":"%s"}
                                """.formatted(slot7.getId(), end1.minusSeconds(60), end2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"));

        // TC-18: another driver gets 403 Forbidden cancelling driver's booking
        mockMvc.perform(delete("/api/bookings/{id}", bookingId)
                        .with(csrf()).with(user(otherDriver)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/bookings/mine").with(user(driver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(delete("/api/bookings/{id}", bookingId)
                        .with(csrf()).with(user(driver)))
                .andExpect(status().isNoContent());
    }

    @Test
    void noShowBookingExpiresAfterTwentyMinutes_TC17() {
        UserPrincipal driver = driver();
        SlotEntity slot5 = slots.findWithSectionByLotId(1L).stream()
                .filter(s -> s.label().equals("S1-05"))
                .findFirst().orElseThrow();
        Instant pastStart = Instant.now().minus(25, ChronoUnit.MINUTES);

        Long bookingId = tx.execute(status -> {
            slot5.setStatus(SlotStatus.RESERVED);
            slots.save(slot5);
            return bookings.save(new BookingEntity(
                    driver.getId(), slot5, "NOS123", pastStart, pastStart.plus(1, ChronoUnit.HOURS),
                    BookingStatus.CONFIRMED, pastStart.minus(1, ChronoUnit.HOURS)
            )).getId();
        });

        int expiredCount = bookingService.expireNoShows();
        assertThat(expiredCount).isEqualTo(1);
        assertThat(bookings.findById(bookingId).orElseThrow().getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(slots.findById(slot5.getId()).orElseThrow().getStatus()).isEqualTo(SlotStatus.FREE);
    }

    @Test
    void fullVisitFromBookingToExitDeclinedRetryIdempotentPaymentAndReceipt_TC16_TC21_TC22() throws Exception {
        UserPrincipal driver = driver();
        UserPrincipal guard = guard();

        SlotEntity slot8 = slots.findWithSectionByLotId(2L).stream() // Blue Area HOURLY Rs 50/hr
                .filter(s -> s.label().equals("S1-08"))
                .findFirst().orElseThrow();

        Instant now = Instant.now();
        bookings.save(new BookingEntity(
                driver.getId(), slot8, "MCI123",
                now.minus(5, ChronoUnit.MINUTES),
                now.plus(2, ChronoUnit.HOURS),
                BookingStatus.CONFIRMED,
                now.minus(10, ChronoUnit.MINUTES)
        ));

        // Guard admits booked plate -> assigned S1-08 (TC-16)
        MvcResult entryRes = mockMvc.perform(post("/api/gates/2/entry/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"plate":"MCI-123","issueTicket":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignedSlotLabel").value("S1-08"))
                .andExpect(jsonPath("$.bookingId").isNumber())
                .andReturn();
        long sessionId = objectMapper.readTree(entryRes.getResponse().getContentAsString()).path("id").asLong();

        // Backdate entryAt by 90 minutes so hourly tariff bills 2 started hours = 10000 paisa (Rs 100)
        tx.executeWithoutResult(status -> {
            ParkingSessionEntity ps = sessions.findById(sessionId).orElseThrow();
            ps.setEntryAt(Instant.now().minus(90, ChronoUnit.MINUTES));
            sessions.save(ps);
        });

        // Guard triggers exit -> AWAITING_PAYMENT, barrierOpen=false
        mockMvc.perform(post("/api/gates/2/exit/manual")
                        .with(csrf()).with(user(guard))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionId":%d}
                                """.formatted(sessionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.feePaisa").value(10000))
                .andExpect(jsonPath("$.barrierOpen").value(false));

        // Driver lists sessions
        mockMvc.perform(get("/api/sessions/mine").with(user(driver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$[0].feePaisa").value(10000));

        // TC-21: Driver clicks Decline -> barrierOpen=false, status=AWAITING_PAYMENT
        mockMvc.perform(post("/api/sessions/{id}/payments", sessionId)
                        .with(csrf()).with(user(driver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"method":"CARD_SIM","outcome":"DECLINE","idempotencyKey":"attempt-decline-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.sessionStatus").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.barrierOpen").value(false))
                .andExpect(jsonPath("$.receiptNo").doesNotExist());

        // Driver approves with new idempotency key -> CLOSED + receipt
        MvcResult payRes = mockMvc.perform(post("/api/sessions/{id}/payments", sessionId)
                        .with(csrf()).with(user(driver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"method":"CARD_SIM","outcome":"APPROVE","idempotencyKey":"attempt-approve-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.sessionStatus").value("CLOSED"))
                .andExpect(jsonPath("$.barrierOpen").value(true))
                .andExpect(jsonPath("$.receiptNo").isString())
                .andReturn();
        String receiptNo = objectMapper.readTree(payRes.getResponse().getContentAsString()).path("receiptNo").asString();

        // TC-22: Double-click with same idempotencyKey returns identical payment & receipt without duplicate rows
        mockMvc.perform(post("/api/sessions/{id}/payments", sessionId)
                        .with(csrf()).with(user(driver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"method":"CARD_SIM","outcome":"APPROVE","idempotencyKey":"attempt-approve-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receiptNo").value(receiptNo));

        assertThat(payments.findBySessionIdInAndStatus(List.of(sessionId), "SUCCEEDED")).hasSize(1);
        assertThat(receipts.count()).isEqualTo(1);

        // Receipt endpoint + Classic Java UI views
        mockMvc.perform(get("/api/receipts/{no}", receiptNo).with(user(driver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receiptNo").value(receiptNo))
                .andExpect(jsonPath("$.amountPaisa").value(10000))
                .andExpect(jsonPath("$.plate").value("MCI123"));

        mockMvc.perform(get("/classic/book").with(user(driver))).andExpect(status().isOk());
        mockMvc.perform(get("/classic/receipts/{no}", receiptNo).with(user(driver))).andExpect(status().isOk());
        mockMvc.perform(get("/classic/receipts/{no}", receiptNo).with(user(guard))).andExpect(status().isOk());
    }
}
