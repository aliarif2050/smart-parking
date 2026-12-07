package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link PlateReadEntity}.
 */
public interface PlateReadRepository extends JpaRepository<PlateReadEntity, Long> {

    List<PlateReadEntity> findByGateOrderByCapturedAtDescIdDesc(String gate);
}
