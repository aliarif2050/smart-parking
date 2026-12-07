package pk.edu.nust.mcs.parking.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.auth.AuthService;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import pk.edu.nust.mcs.parking.web.dto.AuthDtos.LoginRequest;
import pk.edu.nust.mcs.parking.web.dto.AuthDtos.RegisterRequest;
import pk.edu.nust.mcs.parking.web.dto.AuthDtos.UserResponse;

/**
 * REST authentication endpoints backed by Spring Security session cookies and CSRF tokens.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;

    public AuthController(
            AuthService authService,
            AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository) {
        this.authService = authService;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        AuthService.UserSummary created = authService.registerDriver(
                request.fullName(),
                request.email(),
                request.password()
        );
        return new UserResponse(created.id(), created.fullName(), created.email(), created.role());
    }

    @PostMapping("/login")
    public UserResponse login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        Authentication auth = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(normalizedEmail, request.password())
        );

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);

        // SC:CAST-DOWN - principal is created by JpaUserDetailsService as UserPrincipal
        if (!(auth.getPrincipal() instanceof UserPrincipal principal)) {
            throw new IllegalStateException("Unexpected principal type");
        }
        return toResponse(principal);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse,
            Authentication authentication) {
        new SecurityContextLogoutHandler().logout(httpRequest, httpResponse, authentication);
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return toResponse(principal);
    }

    @GetMapping("/csrf")
    public void csrf(CsrfToken token) {
        // Accessing CsrfToken forces deferred token materialization into cookie/session
        token.getToken();
    }

    private static UserResponse toResponse(UserPrincipal principal) {
        return new UserResponse(
                principal.getId(),
                principal.getFullName(),
                principal.getEmail(),
                principal.getRole()
        );
    }
}
