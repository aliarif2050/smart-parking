package pk.edu.nust.mcs.parking;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import pk.edu.nust.mcs.parking.application.replay.ScenarioClock;

@SpringBootApplication
@EnableScheduling
public class SmartParkingApplication {

    private static final Logger log = LoggerFactory.getLogger(SmartParkingApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(SmartParkingApplication.class, args);
    }

    /**
     * System UTC clock injected across application and domain services so time can be
     * replaced deterministically in tests and scenario replay.
     */
    @Bean
    public Clock systemUtcClock() {
        return ScenarioClock.delegatingSystemUtcClock();
    }

    /**
     * Logs whether JVM assertions (-ea) are enabled at startup for viva visibility.
     */
    @Bean
    public ApplicationRunner assertionStatusLogger() {
        return args -> {
            boolean enabled = SmartParkingApplication.class.desiredAssertionStatus();
            if (enabled) {
                log.info("JVM assertions (-ea) are ENABLED");
            } else {
                log.warn("JVM assertions (-ea) are DISABLED. Start with -ea to enforce domain assert invariants.");
            }
        };
    }
}
