package pk.edu.nust.mcs.parking.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Forwards React SPA client-side routes to {@code /index.html} using Spring Boot 4
 * {@code PathPatternParser}-compatible explicit route patterns.
 */
@Controller
public class SpaForwardController {

    @GetMapping({
            "/login",
            "/register",
            "/guard",
            "/monitor",
            "/monitor/{lotId}",
            "/book",
            "/book/{lotId}",
            "/my/bookings",
            "/my/sessions",
            "/receipt/{no}",
            "/vision",
            "/admin",
            "/admin/alerts",
            "/admin/reports",
            "/admin/setup",
            "/display/{gateId}"
    })
    public String forwardSpa() {
        return "forward:/index.html";
    }
}
