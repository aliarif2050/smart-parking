package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link VisionJobEntity}.
 */
public interface VisionJobRepository extends JpaRepository<VisionJobEntity, Long> {

    Optional<VisionJobEntity> findByJobKey(String jobKey);

    boolean existsByJobKey(String jobKey);

    List<VisionJobEntity> findAllByOrderByCreatedAtDescIdDesc();
}
