package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for application users.
 */
public interface UserRepository extends JpaRepository<UserEntity, Long> {

    // SC:OPTIONAL - absence of a matching account is explicit
    Optional<UserEntity> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);
}
