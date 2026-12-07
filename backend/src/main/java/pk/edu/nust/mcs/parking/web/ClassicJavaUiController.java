package pk.edu.nust.mcs.parking.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pk.edu.nust.mcs.parking.application.AlertService;
import pk.edu.nust.mcs.parking.application.AnalyticsService;
import pk.edu.nust.mcs.parking.application.BillingService;
import pk.edu.nust.mcs.parking.application.BillingService.PaymentView;
import pk.edu.nust.mcs.parking.application.BookingService;
import pk.edu.nust.mcs.parking.application.EntryService;
import pk.edu.nust.mcs.parking.application.EntryService.EntryCameraOutcome;
import pk.edu.nust.mcs.parking.application.EntryService.EntryManualOutcome;
import pk.edu.nust.mcs.parking.application.ExitService;
import pk.edu.nust.mcs.parking.application.ExitService.ExitCameraOutcome;
import pk.edu.nust.mcs.parking.application.ExitService.ExitManualOutcome;
import pk.edu.nust.mcs.parking.application.ExplanationService;
import pk.edu.nust.mcs.parking.application.LotQueryService;
import pk.edu.nust.mcs.parking.application.LotQueryService.LotSlotsView;
import pk.edu.nust.mcs.parking.application.LotQueryService.LotSummaryView;
import pk.edu.nust.mcs.parking.application.SlotService;
import pk.edu.nust.mcs.parking.application.SlotService.ObservationOutcome;
import pk.edu.nust.mcs.parking.application.SlotService.RelocateOutcome;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.PaymentMethod;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway.SimulatedOutcome;
import pk.edu.nust.mcs.parking.domain.error.ParkingException;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

/**
 * Pure Java (Thymeleaf) UI shell delegating directly to the same Spring services used by REST controllers.
 */
@Controller
@RequestMapping("/classic")
public class ClassicJavaUiController {

    private final LotQueryService lotQueryService;
    private final EntryService entryService;
    private final ExitService exitService;
    private final SlotService slotService;
    private final AlertService alertService;
    private final AnalyticsService analyticsService;
    private final ExplanationService explanationService;
    private final BookingService bookingService;
    private final BillingService billingService;
    private final ParkingSessionRepository sessionRepository;
    private final SlotRepository slotRepository;

    public ClassicJavaUiController(
            LotQueryService lotQueryService,
            EntryService entryService,
            ExitService exitService,
            SlotService slotService,
            AlertService alertService,
            AnalyticsService analyticsService,
            ExplanationService explanationService,
            BookingService bookingService,
            BillingService billingService,
            ParkingSessionRepository sessionRepository,
            SlotRepository slotRepository) {
        this.lotQueryService = lotQueryService;
        this.entryService = entryService;
        this.exitService = exitService;
        this.slotService = slotService;
        this.alertService = alertService;
        this.analyticsService = analyticsService;
        this.explanationService = explanationService;
        this.bookingService = bookingService;
        this.billingService = billingService;
        this.sessionRepository = sessionRepository;
        this.slotRepository = slotRepository;
    }

    @GetMapping("/login")
    public String login() {
        return "classic-login";
    }

    @GetMapping({"", "/"})
    public String home(@AuthenticationPrincipal UserPrincipal principal, Model model) {
        model.addAttribute("user", principal);
        model.addAttribute("lots", lotQueryService.listLots());
        return "classic-home";
    }

    @GetMapping("/guard")
    public String guard(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "1") long lotId,
            Model model) {
        requireGuard(principal);
        List<LotSummaryView> lots = lotQueryService.listLots();
        model.addAttribute("user", principal);
        model.addAttribute("lots", lots);
        model.addAttribute("lotId", lotId);
        model.addAttribute("lotSlots", lotQueryService.getLotSlots(lotId));
        model.addAttribute("activeSessions",
                sessionRepository.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lotId, SessionStatus.ACTIVE));
        model.addAttribute("alerts", alertService.listAlerts(lotId, false, null));
        return "classic-guard";
    }

    @PostMapping("/guard/entry-sim")
    public String guardSimEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam(required = false) String simulatedPlate,
            @RequestParam(required = false) Double simulatedConfidence,
            RedirectAttributes redirect) {
        requireGuard(principal);
        try {
            EntryCameraOutcome outcome = entryService.enter(
                    String.valueOf(lotId),
                    CapturedFrame.ofSimulated(String.valueOf(lotId), simulatedPlate, simulatedConfidence)
            );
            if ("ACCEPTED".equals(outcome.outcome())) {
                redirect.addFlashAttribute("statusMessage",
                        "Camera entry accepted: " + outcome.normalisedPlate()
                                + " -> " + outcome.session().assignedSlotLabel()
                                + " (Ticket " + outcome.session().ticketCode() + ")");
            } else {
                redirect.addFlashAttribute("errorMessage",
                        "Low confidence (" + "%.2f".formatted(outcome.confidence())
                                + ") for '" + outcome.rawText() + "'. Use manual plate or QR ticket.");
            }
        } catch (PlateRecognitionException ex) {
            redirect.addFlashAttribute("errorMessage", "Recognizer unavailable: " + ex.getMessage());
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/guard?lotId=" + lotId;
    }

    @PostMapping("/guard/entry-manual")
    public String guardManualEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam(required = false) String plate,
            @RequestParam(defaultValue = "false") boolean issueTicket,
            RedirectAttributes redirect) {
        requireGuard(principal);
        try {
            EntryManualOutcome outcome = (plate != null && !plate.isBlank() && !issueTicket)
                    ? entryService.enter(String.valueOf(lotId), PlateNumber.of(plate))
                    : entryService.issueQrTicket(String.valueOf(lotId));
            redirect.addFlashAttribute("statusMessage",
                    "Manual entry opened session #" + outcome.session().id()
                            + " -> " + outcome.session().assignedSlotLabel()
                            + " (Ticket " + outcome.session().ticketCode() + ")");
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/guard?lotId=" + lotId;
    }

    @PostMapping("/guard/exit-sim")
    public String guardSimExit(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam(required = false) String simulatedPlate,
            @RequestParam(required = false) Double simulatedConfidence,
            RedirectAttributes redirect) {
        requireGuard(principal);
        try {
            ExitCameraOutcome outcome = exitService.exitByCamera(
                    String.valueOf(lotId),
                    CapturedFrame.ofSimulated(String.valueOf(lotId), simulatedPlate, simulatedConfidence)
            );
            if ("AMBIGUOUS".equals(outcome.outcome())) {
                redirect.addFlashAttribute("errorMessage",
                        "Ambiguous fuzzy exit for '" + outcome.normalisedPlate() + "'; select exact session manually.");
            } else if ("MANUAL_REQUIRED".equals(outcome.outcome())) {
                redirect.addFlashAttribute("errorMessage",
                        "Low confidence exit read '" + outcome.rawText() + "'; use manual lookup.");
            } else {
                redirect.addFlashAttribute("statusMessage",
                        "Exit settled for " + outcome.session().plate()
                                + ": status=" + outcome.session().status()
                                + ", fee=" + outcome.session().feePaisa() + " paisa");
            }
        } catch (PlateRecognitionException ex) {
            redirect.addFlashAttribute("errorMessage", "Recognizer unavailable: " + ex.getMessage());
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/guard?lotId=" + lotId;
    }

    @PostMapping("/guard/exit-manual")
    public String guardManualExit(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam(required = false) Long sessionId,
            @RequestParam(required = false) String ticketCode,
            @RequestParam(required = false) String plate,
            RedirectAttributes redirect) {
        requireGuard(principal);
        try {
            ExitManualOutcome outcome = exitService.exitManual(String.valueOf(lotId), sessionId, ticketCode, plate);
            redirect.addFlashAttribute("statusMessage",
                    "Manual exit settled session #" + outcome.session().id()
                            + ": status=" + outcome.session().status()
                            + ", fee=" + outcome.session().feePaisa() + " paisa");
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/guard?lotId=" + lotId;
    }

    @PostMapping("/guard/relocate")
    public String guardRelocate(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam long sessionId,
            @RequestParam long actualSlotId,
            @RequestParam(required = false) String reason,
            RedirectAttributes redirect) {
        requireGuard(principal);
        try {
            RelocateOutcome outcome = slotService.relocateSession(sessionId, actualSlotId, reason);
            redirect.addFlashAttribute("statusMessage",
                    "Session #" + outcome.sessionId() + " relocated to " + outcome.actualSlotLabel());
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/guard?lotId=" + lotId;
    }

    @PostMapping("/guard/alerts/{id}/ack")
    public String guardAckAlert(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable long id,
            @RequestParam long lotId,
            RedirectAttributes redirect) {
        requireGuard(principal);
        alertService.acknowledge(id, principal.getId());
        redirect.addFlashAttribute("statusMessage", "Acknowledged alert #" + id);
        return "redirect:/classic/guard?lotId=" + lotId;
    }

    @GetMapping("/monitor")
    public String monitor(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "1") long lotId,
            @RequestParam(required = false) Long eventId,
            Model model) {
        requireStaff(principal);
        LotSlotsView lotSlots = lotQueryService.getLotSlots(lotId);
        List<DecisionEventEntity> recentEvents = explanationService.recentLotEvents(lotId);
        model.addAttribute("user", principal);
        model.addAttribute("lots", lotQueryService.listLots());
        model.addAttribute("lotId", lotId);
        model.addAttribute("lotSlots", lotSlots);
        model.addAttribute("recentEvents", recentEvents);
        model.addAttribute("alerts", alertService.listAlerts(lotId, false, null));
        if (eventId != null) {
            model.addAttribute("selectedExplanation", explanationService.getExplanation(eventId));
        } else if (!recentEvents.isEmpty()) {
            model.addAttribute("selectedExplanation", explanationService.getExplanation(recentEvents.getFirst().getId()));
        }
        return "classic-monitor";
    }

    @PostMapping("/monitor/observe")
    public String monitorObserve(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam long slotId,
            @RequestParam boolean occupied,
            @RequestParam(defaultValue = "0.90") double coverage,
            RedirectAttributes redirect) {
        requireStaff(principal);
        try {
            ObservationOutcome outcome = slotService.recordObservation(slotId, occupied, coverage, null, null, "CLASSIC_UI");
            redirect.addFlashAttribute("statusMessage",
                    "Observation on " + outcome.label() + ": stateChanged=" + outcome.stateChanged()
                            + ", resolution=" + outcome.resolution());
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/monitor?lotId=" + lotId;
    }

    @GetMapping("/display")
    public String display(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "1") long gateId,
            Model model) {
        requireStaff(principal);
        var lot = lotQueryService.resolveLotByGateId(String.valueOf(gateId));
        List<ParkingSessionEntity> active =
                sessionRepository.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lot.getId(), SessionStatus.ACTIVE);
        ParkingSessionEntity latest = active.isEmpty() ? null : active.getLast();
        String slotLabel = "READY";
        String maskedPlate = "---";
        String ticketCode = "";
        String message = "Welcome to " + lot.getName() + " Parking";
        if (latest != null) {
            SlotEntity slot = slotRepository.findById(latest.getAssignedSlotId()).orElse(null);
            slotLabel = slot != null ? slot.displayLabel() : ("Slot #" + latest.getAssignedSlotId());
            maskedPlate = EntryService.maskPlate(latest.getPlate());
            ticketCode = latest.getTicketCode();
            message = "Proceed to " + slotLabel;
        }
        model.addAttribute("user", principal);
        model.addAttribute("gateId", gateId);
        model.addAttribute("lot", lot);
        model.addAttribute("slotLabel", slotLabel);
        model.addAttribute("maskedPlate", maskedPlate);
        model.addAttribute("ticketCode", ticketCode);
        model.addAttribute("message", message);
        return "classic-display";
    }

    @GetMapping("/book")
    public String book(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "1") long lotId,
            Model model) {
        requireDriver(principal);
        model.addAttribute("user", principal);
        model.addAttribute("lots", lotQueryService.listLots());
        model.addAttribute("lotId", lotId);
        model.addAttribute("availability", lotQueryService.getAvailability(lotId, null, null));
        model.addAttribute("bookings", bookingService.getMyBookings(principal.getId()));
        model.addAttribute("sessions", billingService.getMySessions(principal.getId()));
        return "classic-book";
    }

    @PostMapping("/book")
    public String createClassicBooking(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long lotId,
            @RequestParam long slotId,
            @RequestParam String plate,
            @RequestParam Instant startAt,
            @RequestParam Instant endAt,
            RedirectAttributes redirect) {
        requireDriver(principal);
        try {
            var created = bookingService.createBooking(principal.getId(), slotId, plate, startAt, endAt);
            redirect.addFlashAttribute("statusMessage",
                    "Booking #" + created.id() + " confirmed for " + created.slotLabel()
                            + " (" + created.plate() + ")");
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/book?lotId=" + lotId;
    }

    @PostMapping("/bookings/{id}/cancel")
    public String cancelClassicBooking(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable long id,
            @RequestParam(defaultValue = "1") long lotId,
            RedirectAttributes redirect) {
        requireDriver(principal);
        try {
            bookingService.cancelBooking(principal.getId(), id);
            redirect.addFlashAttribute("statusMessage", "Cancelled booking #" + id);
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/classic/book?lotId=" + lotId;
    }

    @PostMapping("/sessions/{id}/pay")
    public String payClassicSession(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable long id,
            @RequestParam(defaultValue = "1") long lotId,
            @RequestParam(defaultValue = "CARD_SIM") PaymentMethod method,
            @RequestParam(defaultValue = "APPROVE") SimulatedOutcome outcome,
            RedirectAttributes redirect) {
        if (principal == null || (principal.getRole() != Role.DRIVER && principal.getRole() != Role.GUARD)) {
            throw new AccessDeniedException("Driver or Guard role required");
        }
        try {
            PaymentView res = billingService.processPayment(
                    id, principal, method, outcome, UUID.randomUUID().toString()
            );
            if ("SUCCEEDED".equals(res.status()) && res.receiptNo() != null) {
                return "redirect:/classic/receipts/" + res.receiptNo();
            }
            redirect.addFlashAttribute("errorMessage", res.message());
        } catch (ParkingException | IllegalArgumentException ex) {
            redirect.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return principal.getRole() == Role.GUARD
                ? "redirect:/classic/guard?lotId=" + lotId
                : "redirect:/classic/book?lotId=" + lotId;
    }

    @GetMapping("/receipts/{no}")
    public String classicReceipt(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String no,
            Model model) {
        if (principal == null || (principal.getRole() != Role.DRIVER && principal.getRole() != Role.GUARD)) {
            throw new AccessDeniedException("Driver or Guard role required");
        }
        model.addAttribute("user", principal);
        model.addAttribute("receipt", billingService.getReceipt(no, principal));
        return "classic-receipt";
    }

    @GetMapping("/admin")
    public String admin(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "1") long lotId,
            Model model) {
        requireAdmin(principal);
        model.addAttribute("user", principal);
        model.addAttribute("lots", lotQueryService.listLots());
        model.addAttribute("lotId", lotId);
        model.addAttribute("dwell", analyticsService.buildDwell(lotId, null, null));
        model.addAttribute("revenue", analyticsService.buildRevenue(lotId, 30));
        model.addAttribute("repeat", analyticsService.buildRepeatVisitors(lotId));
        model.addAttribute("forecast", analyticsService.buildForecast(lotId, 24));
        model.addAttribute("utilisation", analyticsService.buildUtilisation(lotId));
        model.addAttribute("alerts", alertService.listAlerts(lotId, null, null));
        return "classic-admin";
    }

    @PostMapping("/admin/alerts/{id}/ack")
    public String adminAckAlert(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable long id,
            @RequestParam(defaultValue = "1") long lotId,
            RedirectAttributes redirect) {
        requireAdmin(principal);
        alertService.acknowledge(id, principal.getId());
        redirect.addFlashAttribute("statusMessage", "Acknowledged alert #" + id);
        return "redirect:/classic/admin?lotId=" + lotId;
    }

    private static void requireAdmin(UserPrincipal principal) {
        if (principal == null || principal.getRole() != Role.ADMIN) {
            throw new AccessDeniedException("Admin role required");
        }
    }

    private static void requireDriver(UserPrincipal principal) {
        if (principal == null || principal.getRole() != Role.DRIVER) {
            throw new AccessDeniedException("Driver role required");
        }
    }

    private static void requireGuard(UserPrincipal principal) {
        if (principal == null || principal.getRole() != Role.GUARD) {
            throw new AccessDeniedException("Guard role required");
        }
    }

    private static void requireStaff(UserPrincipal principal) {
        if (principal == null || (principal.getRole() != Role.GUARD && principal.getRole() != Role.ADMIN)) {
            throw new AccessDeniedException("Staff role required");
        }
    }
}
