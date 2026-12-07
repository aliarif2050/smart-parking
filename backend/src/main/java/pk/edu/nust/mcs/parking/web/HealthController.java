package pk.edu.nust.mcs.parking.web;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.SmartParkingApplication;
import pk.edu.nust.mcs.parking.web.dto.AuthDtos.HealthResponse;

/**
 * Health and role-verification status endpoints.
 */
@RestController
public class HealthController {

    private final Environment environment;
    private final String visionMode;

    public HealthController(
            Environment environment,
            @Value("${parking.vision.mode:simulated}") String visionMode) {
        this.environment = environment;
        this.visionMode = visionMode;
    }

    @GetMapping("/api/health")
    public HealthResponse health() {
        return new HealthResponse(
                "UP",
                SmartParkingApplication.class.desiredAssertionStatus(),
                visionMode,
                List.of(environment.getActiveProfiles())
        );
    }

    @GetMapping("/api/admin/status")
    public Map<String, Object> adminStatus() {
        return Map.of(
                "status", "UP",
                "visionMode", visionMode,
                "assertionsEnabled", SmartParkingApplication.class.desiredAssertionStatus()
        );
    }
}
