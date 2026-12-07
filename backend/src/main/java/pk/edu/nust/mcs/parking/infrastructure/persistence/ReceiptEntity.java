package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistence entity mapped to {@code receipt}.
 */
@Entity
@Table(name = "receipt")
public class ReceiptEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false, unique = true)
    private Long paymentId;

    @Column(name = "receipt_no", nullable = false, unique = true, length = 64)
    private String receiptNo;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    protected ReceiptEntity() {
    }

    public ReceiptEntity(Long paymentId, String receiptNo, Instant issuedAt) {
        this.paymentId = paymentId;
        this.receiptNo = receiptNo;
        this.issuedAt = issuedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public String getReceiptNo() {
        return receiptNo;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }
}
