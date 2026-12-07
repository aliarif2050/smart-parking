package pk.edu.nust.mcs.parking.infrastructure.seed;

import java.time.Clock;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;

/**
 * Seeds one demo user per role exclusively when the {@code demo} profile is active.
 * Runs via {@link SmartInitializingSingleton} inside a transaction before Tomcat begins
 * accepting HTTP traffic.
 */
@Component
@Profile("demo")
public class DemoAccountSeeder implements SmartInitializingSingleton {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final String driverPassword;
    private final String guardPassword;
    private final String adminPassword;

    public DemoAccountSeeder(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            Clock clock,
            TransactionTemplate transactionTemplate,
            @Value("${parking.demo.driver-password:Driver123!}") String driverPassword,
            @Value("${parking.demo.guard-password:Guard123!}") String guardPassword,
            @Value("${parking.demo.admin-password:Admin123!}") String adminPassword) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.transactionTemplate = transactionTemplate;
        this.driverPassword = driverPassword;
        this.guardPassword = guardPassword;
        this.adminPassword = adminPassword;
    }

    @Override
    public void afterSingletonsInstantiated() {
        seedAll();
    }

    public void seedAll() {
        transactionTemplate.executeWithoutResult(status -> {
            seedIfAbsent("Demo Driver", "driver@smartparking.local", driverPassword, Role.DRIVER);
            seedIfAbsent("Demo Guard", "guard@smartparking.local", guardPassword, Role.GUARD);
            seedIfAbsent("Demo Admin", "admin@smartparking.local", adminPassword, Role.ADMIN);
        });
    }

    private void seedIfAbsent(String fullName, String email, String rawPassword, Role role) {
        if (!users.existsByEmailIgnoreCase(email)) {
            users.save(new UserEntity(
                    fullName,
                    email,
                    passwordEncoder.encode(rawPassword),
                    role,
                    true,
                    clock.instant()
            ));
        }
    }
}
