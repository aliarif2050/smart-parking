package pk.edu.nust.mcs.parking.infrastructure.security;

import java.util.Locale;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;

/**
 * Loads {@link UserPrincipal} records from PostgreSQL/H2 via JPA.
 */
@Service
public class JpaUserDetailsService implements UserDetailsService {

    private final UserRepository users;

    public JpaUserDetailsService(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (username == null || username.isBlank()) {
            throw new UsernameNotFoundException("Invalid credentials");
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        UserEntity entity = users.findByEmailIgnoreCase(normalized)
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
        return new UserPrincipal(
                entity.getId(),
                entity.getFullName(),
                entity.getEmail(),
                entity.getPasswordHash(),
                entity.getRole(),
                entity.isEnabled()
        );
    }
}
