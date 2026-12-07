package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link VehicleFingerprintEntity}.
 */
public interface VehicleFingerprintRepository extends JpaRepository<VehicleFingerprintEntity, Long> {

    Optional<VehicleFingerprintEntity> findFirstBySessionIdOrderByIdDesc(Long sessionId);

    List<VehicleFingerprintEntity> findBySessionIdIn(Collection<Long> sessionIds);
}
