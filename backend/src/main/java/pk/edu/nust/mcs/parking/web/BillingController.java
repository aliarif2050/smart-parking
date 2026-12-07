package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.BillingService;
import pk.edu.nust.mcs.parking.application.BillingService.DriverSessionView;
import pk.edu.nust.mcs.parking.application.BillingService.PaymentView;
import pk.edu.nust.mcs.parking.application.BillingService.ReceiptView;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.PaymentRequest;

/**
 * Endpoints for driver session history, simulated idempotent payments, and e-receipts (F4).
 */
@RestController
public class BillingController {

    private final BillingService billingService;

    public BillingController(BillingService billingService) {
        this.billingService = billingService;
    }

    @GetMapping("/api/sessions/mine")
    public List<DriverSessionView> mySessions(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return billingService.getMySessions(principal.getId());
    }

    @PostMapping("/api/sessions/{id}/payments")
    public PaymentView pay(
            @PathVariable long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody PaymentRequest request) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return billingService.processPayment(
                id,
                principal,
                request.method(),
                request.outcome(),
                request.idempotencyKey()
        );
    }

    @GetMapping("/api/receipts/{no}")
    public ReceiptView getReceipt(
            @PathVariable String no,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return billingService.getReceipt(no, principal);
    }
}
