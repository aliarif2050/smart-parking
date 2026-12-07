package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link ReceiptEntity}.
 */
public interface ReceiptRepository extends JpaRepository<ReceiptEntity, Long> {

    Optional<ReceiptEntity> findByPaymentId(Long paymentId);

    Optional<ReceiptEntity> findByReceiptNo(String receiptNo);

    List<ReceiptEntity> findByPaymentIdIn(Collection<Long> paymentIds);

    void deleteByPaymentIdIn(Collection<Long> paymentIds);
}
