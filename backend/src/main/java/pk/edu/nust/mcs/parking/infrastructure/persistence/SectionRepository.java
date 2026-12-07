package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link SectionEntity}.
 */
public interface SectionRepository extends JpaRepository<SectionEntity, Long> {

    List<SectionEntity> findByLotIdOrderByIdAsc(Long lotId);

    boolean existsByLotIdAndCodeIgnoreCase(Long lotId, String code);
}
