package pk.edu.nust.mcs.parking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class AuthAndSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Test
    void healthEndpointIsPublicAndReportsAssertionsEnabled() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.assertionsEnabled").value(true))
                .andExpect(jsonPath("$.visionMode").value("simulated"));
    }

    @Test
    void unauthenticatedMeReturns401ProblemDetailWithoutStackTrace() throws Exception {
        String body = mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain("Exception").doesNotContain("at pk.edu");
    }

    @Test
    void wrongPasswordAndUnknownEmailReturnSame401Message_TC28() throws Exception {
        String wrongPwBody = mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"driver@smartparking.local","password":"WrongPassword!"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String unknownEmailBody = mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"nobody@smartparking.local","password":"WrongPassword!"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(wrongPwBody).isEqualTo(unknownEmailBody);
    }

    @Test
    void registerLoginMeAndLogoutFlowWorksWithBcryptAndCsrf() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Test Driver","email":"test.driver@nust.edu.pk","password":"Password123!"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("test.driver@nust.edu.pk"))
                .andExpect(jsonPath("$.role").value("DRIVER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        UserEntity stored = userRepository.findByEmailIgnoreCase("test.driver@nust.edu.pk").orElseThrow();
        assertThat(stored.getPasswordHash()).startsWith("$2");
        assertThat(stored.getPasswordHash()).doesNotContain("Password123!");

        // Duplicate email returns 409 ProblemDetail
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Duplicate","email":"TEST.DRIVER@nust.edu.pk","password":"Password123!"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"));

        // Invalid input returns 400 ProblemDetail with field errors
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"","email":"bad-email","password":"short"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());

        // Login establishes session
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"test.driver@nust.edu.pk","password":"Password123!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("DRIVER"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(session).isNotNull();

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("test.driver@nust.edu.pk"));

        mockMvc.perform(post("/api/auth/logout").with(csrf()).session(session))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void roleBasedAccessControlProtectsAdminAndGuardRoutes_TC27() throws Exception {
        UserPrincipal driver = new UserPrincipal(101L, "Driver", "d@test.local", "x", Role.DRIVER, true);
        UserPrincipal guard = new UserPrincipal(102L, "Guard", "g@test.local", "x", Role.GUARD, true);
        UserPrincipal admin = new UserPrincipal(103L, "Admin", "a@test.local", "x", Role.ADMIN, true);

        mockMvc.perform(get("/api/admin/status").with(user(driver)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Forbidden"));

        mockMvc.perform(get("/api/admin/status").with(user(guard)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/status").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/api/alerts").with(user(driver)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/gates/1/entry/manual").with(csrf()).with(user(driver)))
                .andExpect(status().isForbidden());
    }

    @Test
    void classicJavaUiLoginPageAndProtectedRedirectWork() throws Exception {
        mockMvc.perform(get("/classic/login"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/classic"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/classic/login"));

        UserPrincipal driver = new UserPrincipal(101L, "Driver", "d@test.local", "x", Role.DRIVER, true);
        mockMvc.perform(get("/classic").with(user(driver)))
                .andExpect(status().isOk());
    }

    @Test
    void seededDemoAccountsCanAuthenticateWithExpectedRoles() throws Exception {
        assertDemoLogin("driver@smartparking.local", "Driver123!", "DRIVER");
        assertDemoLogin("guard@smartparking.local", "Guard123!", "GUARD");
        assertDemoLogin("admin@smartparking.local", "Admin123!", "ADMIN");
    }

    private void assertDemoLogin(String email, String password, String expectedRole) throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value(expectedRole));
    }
}
