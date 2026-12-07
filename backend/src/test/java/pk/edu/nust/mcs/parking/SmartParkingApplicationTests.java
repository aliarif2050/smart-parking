package pk.edu.nust.mcs.parking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoAccountSeeder;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;

@SpringBootTest
@ActiveProfiles("demo")
class SmartParkingApplicationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FlaggedPlateRepository flaggedPlateRepository;

    @Autowired
    private ParkingSessionRepository parkingSessionRepository;

    @Autowired
    private DemoAccountSeeder demoAccountSeeder;

    @Autowired
    private DemoDataSeeder demoDataSeeder;

    @Test
    void contextLoadsWithMigrationsReferenceDataAndDemoAccounts() {
        assertThat(SmartParkingApplication.class.desiredAssertionStatus()).isTrue();

        Integer lots = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM parking_lot", Integer.class);
        Integer sections = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM section", Integer.class);
        Integer slots = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM slot", Integer.class);
        Integer tariffs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tariff", Integer.class);

        assertThat(lots).isEqualTo(3);
        assertThat(sections).isEqualTo(12);
        assertThat(slots).isEqualTo(120);
        assertThat(tariffs).isEqualTo(3);

        assertThat(userRepository.existsByEmailIgnoreCase("driver@smartparking.local")).isTrue();
        assertThat(userRepository.existsByEmailIgnoreCase("guard@smartparking.local")).isTrue();
        assertThat(userRepository.existsByEmailIgnoreCase("admin@smartparking.local")).isTrue();
        assertThat(flaggedPlateRepository.findByPlateAndActiveTrue(DemoDataSeeder.DEMO_FLAGGED_PLATE)).isPresent();
        assertThat(parkingSessionRepository.count()).isGreaterThan(500);

        // Re-running seeders must be idempotent
        long beforeUsers = userRepository.count();
        long beforeFlagged = flaggedPlateRepository.count();
        long beforeSessions = parkingSessionRepository.count();
        demoAccountSeeder.seedAll();
        demoDataSeeder.seedAll();
        assertThat(userRepository.count()).isEqualTo(beforeUsers);
        assertThat(flaggedPlateRepository.count()).isEqualTo(beforeFlagged);
        assertThat(parkingSessionRepository.count()).isEqualTo(beforeSessions);
    }
}
