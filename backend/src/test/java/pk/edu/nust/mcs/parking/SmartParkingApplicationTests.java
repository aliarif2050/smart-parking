package pk.edu.nust.mcs.parking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoAccountSeeder;

@SpringBootTest
@ActiveProfiles("demo")
class SmartParkingApplicationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DemoAccountSeeder demoAccountSeeder;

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

        // Re-running seeder must be idempotent
        long before = userRepository.count();
        demoAccountSeeder.seedAll();
        assertThat(userRepository.count()).isEqualTo(before);
    }
}
