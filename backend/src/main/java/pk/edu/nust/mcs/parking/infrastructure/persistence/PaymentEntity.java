package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistence entity mapped to {@code payment}.
 */
@Entity
@Table(name = "payment")
public class PaymentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "amount_paisa", nullable = false)
    private long amountPaisa;

    @Column(name = "method", nullable = false, length = 32)
    private String method;

    @Column(name = "status", nullable = false, length = 24)
    private String status;

    @Column(name = "gateway_ref", length = 120)
    private String gatewayRef;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 120)
    private String idempotencyKey;

    @Column(name = "paid_at")
    private Instant paidAt;

    protected PaymentEntity() {
    }

    public PaymentEntity(
            Long sessionId,
            long amountPaisa,
            String method,
            String status,
            String gatewayRef,
            String idempotencyKey,
            Instant paidAt) {
        this.sessionId = sessionId;
        this.amountPaisa = amountPaisa;
        this.method = method;
        this.status = status;
        this.gatewayRef = gatewayRef;
        this.idempotencyKey = idempotencyKey;
        this.paidAt = paidAt;
    }

    public Long getId() {
        return id;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public long getAmountPaisa() {
        return amountPaisa;
    }

    public String getMethod() {
        return method;
    }

    public String getStatus() {
        return status;
    }

    public String getGatewayRef() {
        return gatewayRef;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getPaidAt() {
        return paidAt;
    }
}
