package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link ReplayRunEntity}.
 */
public interface ReplayRunRepository extends JpaRepository<ReplayRunEntity, Long> {

    List<ReplayRunEntity> findByJobIdOrderByIdDesc(Long jobId);

    List<ReplayRunEntity> findAllByOrderByIdDesc();
}
