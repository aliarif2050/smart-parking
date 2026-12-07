package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;

/**
 * Spring Data repository for {@link AlertEntity}.
 */
public interface AlertRepository extends JpaRepository<AlertEntity, Long> {

    Optional<AlertEntity> findFirstByLotIdAndTypeAndAcknowledgedAtIsNull(Long lotId, AlertType type);

    Optional<AlertEntity> findFirstByLotIdAndTypeAndSessionIdAndAcknowledgedAtIsNull(
            Long lotId, AlertType type, Long sessionId);

    Optional<AlertEntity> findFirstByLotIdAndTypeAndSessionIdIsNullAndMessageAndAcknowledgedAtIsNull(
            Long lotId, AlertType type, String message);

    List<AlertEntity> findAllByOrderByCreatedAtDescIdDesc();

    void deleteBySessionIdIn(java.util.Collection<Long> sessionIds);
}
