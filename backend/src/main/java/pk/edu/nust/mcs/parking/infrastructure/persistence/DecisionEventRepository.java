package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link DecisionEventEntity}.
 */
public interface DecisionEventRepository extends JpaRepository<DecisionEventEntity, Long> {

    List<DecisionEventEntity> findTop50ByLotIdOrderByOccurredAtDescIdDesc(Long lotId);

    void deleteBySessionIdIn(java.util.Collection<Long> sessionIds);
}
