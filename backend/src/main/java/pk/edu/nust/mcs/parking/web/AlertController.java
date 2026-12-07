package pk.edu.nust.mcs.parking.web;

import java.util.List;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.AlertService;
import pk.edu.nust.mcs.parking.application.AlertService.AlertView;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

/**
 * Live operational/security alert feed and acknowledgement endpoints for guards and admins.
 */
@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    @GetMapping
    public List<AlertView> listAlerts(
            @RequestParam(required = false) Long lotId,
            @RequestParam(required = false) Boolean acknowledged,
            @RequestParam(required = false) AlertType type) {
        return alertService.listAlerts(lotId, acknowledged, type);
    }

    @PostMapping("/{id}/ack")
    public AlertView acknowledge(
            @PathVariable long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return alertService.acknowledge(id, principal.getId());
    }
}
