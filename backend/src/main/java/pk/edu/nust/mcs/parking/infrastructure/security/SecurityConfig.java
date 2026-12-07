package pk.edu.nust.mcs.parking.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.autoconfigure.web.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Spring Security configuration: stateful session cookies, CSRF protection,
 * role-based route authorization, and RFC 9457 ProblemDetail error responses for API paths.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        // SC:REUSE - standard BCrypt hashing with built-in salt
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver,
            Environment environment) throws Exception {

        boolean isDemo = environment.acceptsProfiles(Profiles.of("demo"));

        http
            .securityContext(ctx -> ctx.securityContextRepository(securityContextRepository))
            .csrf(csrf -> {
                csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                    .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler());
                if (isDemo) {
                    csrf.ignoringRequestMatchers(PathRequest.toH2Console());
                }
            })
            .headers(headers -> headers.frameOptions(frame -> {
                if (isDemo) {
                    frame.sameOrigin();
                } else {
                    frame.deny();
                }
            }))
            .authorizeHttpRequests(auth -> {
                if (isDemo) {
                    auth.requestMatchers(PathRequest.toH2Console()).permitAll();
                }
                auth
                    .requestMatchers(
                            "/", "/index.html", "/assets/**", "/favicon.ico", "/error",
                            "/classic/login", "/api/health",
                            "/api/auth/register", "/api/auth/login", "/api/auth/logout", "/api/auth/csrf"
                    ).permitAll()
                    .requestMatchers(HttpMethod.GET,
                            "/login", "/register", "/guard", "/monitor", "/monitor/**",
                            "/book", "/book/**", "/my/bookings", "/my/sessions", "/receipt/**",
                            "/vision", "/admin", "/admin/alerts", "/admin/reports", "/admin/setup",
                            "/display/**"
                    ).permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/lots", "/api/lots/*/availability").permitAll()
                    .requestMatchers("/api/auth/me").authenticated()
                    .requestMatchers("/api/admin/**", "/api/vision/**", "/api/replay-runs/**", "/api/demo/**")
                        .hasRole("ADMIN")
                    .requestMatchers("/api/gates/**", "/api/sessions/*/relocate")
                        .hasRole("GUARD")
                    .requestMatchers("/api/lots/*/slots", "/api/slots/*/observations",
                            "/api/alerts/**", "/api/events/*/explanation", "/media/**")
                        .hasAnyRole("GUARD", "ADMIN")
                    .requestMatchers("/api/bookings/**", "/api/sessions/mine")
                        .hasRole("DRIVER")
                    .requestMatchers("/api/sessions/*/payments", "/api/receipts/**")
                        .hasAnyRole("DRIVER", "GUARD")
                    .requestMatchers("/classic/**").authenticated()
                    .anyRequest().authenticated();
            })
            .formLogin(form -> form
                    .loginPage("/classic/login")
                    .loginProcessingUrl("/classic/login")
                    .defaultSuccessUrl("/classic", true)
                    .permitAll()
            )
            .logout(logout -> logout
                    .logoutUrl("/classic/logout")
                    .logoutSuccessUrl("/classic/login?logout")
                    .permitAll()
            )
            .exceptionHandling(ex -> ex
                    .authenticationEntryPoint((request, response, authException) -> {
                        if (isApiRequest(request)) {
                            exceptionResolver.resolveException(request, response, null, authException);
                        } else {
                            response.sendRedirect(request.getContextPath() + "/classic/login");
                        }
                    })
                    .accessDeniedHandler((request, response, accessDeniedException) -> {
                        if (isApiRequest(request)) {
                            exceptionResolver.resolveException(request, response, null, accessDeniedException);
                        } else {
                            response.sendError(HttpServletResponse.SC_FORBIDDEN);
                        }
                    })
            );

        return http.build();
    }

    private static boolean isApiRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri.startsWith("/api/") || uri.startsWith("/media/");
    }

    /**
     * Supports both plain X-XSRF-TOKEN headers from the React SPA and XOR-masked _csrf parameters
     * from Thymeleaf HTML forms and MockMvc csrf() requests.
     */
    private static final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {
        private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
        private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
            xor.handle(request, response, csrfToken);
            csrfToken.get();
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
            if (StringUtils.hasText(request.getHeader(csrfToken.getHeaderName()))) {
                return plain.resolveCsrfTokenValue(request, csrfToken);
            }
            return xor.resolveCsrfTokenValue(request, csrfToken);
        }
    }
}
