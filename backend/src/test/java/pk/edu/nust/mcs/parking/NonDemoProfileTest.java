package pk.edu.nust.mcs.parking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoAccountSeeder;
import pk.edu.nust.mcs.parking.infrastructure.seed.DemoDataSeeder;

@SpringBootTest
@AutoConfigureMockMvc
class NonDemoProfileTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void demoSeederBeanIsAbsentOutsideDemoProfile() throws Exception {
        assertThat(context.getBeansOfType(DemoAccountSeeder.class)).isEmpty();
        assertThat(context.getBeansOfType(DemoDataSeeder.class)).isEmpty();

        UserPrincipal admin = new UserPrincipal(1L, "Admin", "a@test.local", "x", Role.ADMIN, true);
        mockMvc.perform(post("/api/demo/reset").with(csrf()).with(user(admin)))
                .andExpect(status().isNotFound());
    }
}
