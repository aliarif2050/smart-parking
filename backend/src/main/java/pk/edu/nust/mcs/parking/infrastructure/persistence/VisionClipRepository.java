package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link VisionClipEntity}.
 */
public interface VisionClipRepository extends JpaRepository<VisionClipEntity, Long> {

    List<VisionClipEntity> findByJobIdOrderByScenarioStartAscIdAsc(Long jobId);

    Optional<VisionClipEntity> findByJobIdAndClipKey(Long jobId, String clipKey);

    boolean existsByJobIdAndClipKey(Long jobId, String clipKey);
}
