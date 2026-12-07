package pk.edu.nust.mcs.parking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoAccountSeeder;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;

@SpringBootTest
class NonDemoProfileTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void demoSeederBeanIsAbsentOutsideDemoProfile() {
        assertThat(context.getBeansOfType(DemoAccountSeeder.class)).isEmpty();
        assertThat(context.getBeansOfType(DemoDataSeeder.class)).isEmpty();
    }
}
