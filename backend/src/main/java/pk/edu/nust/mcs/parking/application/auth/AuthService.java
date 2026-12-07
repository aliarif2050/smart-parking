package pk.edu.nust.mcs.parking.application.auth;

import java.time.Clock;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;

/**
 * Application service handling driver account registration and user lookups.
 */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public record UserSummary(Long id, String fullName, String email, Role role) { }

    /**
     * requires: fullName, email, and rawPassword are non-blank; email is not yet registered
     * effects:  creates an enabled DRIVER user with BCrypt-hashed password and returns its summary
     */
    @Transactional
    public UserSummary registerDriver(String fullName, String email, String rawPassword) {
        // SC:PRECOND - public registration input validated before persistence
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("full name is required");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email is required");
        }
        if (rawPassword == null || rawPassword.length() < 8) {
            throw new IllegalArgumentException("password must be at least 8 characters");
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("An account with this email already exists");
        }

        // SC:REUSE - Spring Security BCryptPasswordEncoder handles salting and hashing
        String hash = passwordEncoder.encode(rawPassword);
        UserEntity saved = users.save(new UserEntity(
                fullName.trim(),
                normalizedEmail,
                hash,
                Role.DRIVER,
                true,
                clock.instant()
        ));
        return new UserSummary(saved.getId(), saved.getFullName(), saved.getEmail(), saved.getRole());
    }
}
