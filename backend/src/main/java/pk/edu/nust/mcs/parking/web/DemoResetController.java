package pk.edu.nust.mcs.parking.web;

import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;

/**
 * Restores deterministic demo seed state exclusively when the {@code demo} profile is active.
 */
@RestController
@Profile("demo")
@RequestMapping("/api/demo")
public class DemoResetController {

    private final DemoDataSeeder demoDataSeeder;

    public DemoResetController(DemoDataSeeder demoDataSeeder) {
        this.demoDataSeeder = demoDataSeeder;
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        demoDataSeeder.resetDemoData();
        return Map.of("reset", true, "message", "Demo data restored");
    }
}
