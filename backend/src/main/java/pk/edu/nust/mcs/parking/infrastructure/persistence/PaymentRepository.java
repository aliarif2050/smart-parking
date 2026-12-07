package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link PaymentEntity}.
 */
public interface PaymentRepository extends JpaRepository<PaymentEntity, Long> {

    Optional<PaymentEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<PaymentEntity> findFirstBySessionIdAndStatusOrderByIdDesc(Long sessionId, String status);

    List<PaymentEntity> findBySessionIdInAndStatus(Collection<Long> sessionIds, String status);

    List<PaymentEntity> findBySessionIdIn(Collection<Long> sessionIds);

    void deleteBySessionIdIn(Collection<Long> sessionIds);

    List<PaymentEntity> findByStatusAndPaidAtGreaterThanEqualOrderByPaidAtAsc(String status, Instant from);
}
