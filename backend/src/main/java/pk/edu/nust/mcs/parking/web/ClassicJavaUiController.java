package pk.edu.nust.mcs.parking.web;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

/**
 * Pure Java (Thymeleaf) UI shell providing a server-rendered copy alongside the React SPA.
 */
@Controller
@RequestMapping("/classic")
public class ClassicJavaUiController {

    @GetMapping("/login")
    public String login() {
        return "classic-login";
    }

    @GetMapping({"", "/"})
    public String home(@AuthenticationPrincipal UserPrincipal principal, Model model) {
        model.addAttribute("user", principal);
        return "classic-home";
    }
}
