package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link TariffEntity}.
 */
public interface TariffRepository extends JpaRepository<TariffEntity, Long> {

    Optional<TariffEntity> findFirstByLotIdOrderByIdAsc(Long lotId);

    List<TariffEntity> findByLotIdIn(Collection<Long> lotIds);
}
