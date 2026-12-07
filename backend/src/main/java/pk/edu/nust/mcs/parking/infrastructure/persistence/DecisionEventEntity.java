package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistence entity mapped to {@code decision_event} powering {@code /api/events/{id}/explanation}.
 */
@Entity
@Table(name = "decision_event")
public class DecisionEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "lot_id", nullable = false)
    private Long lotId;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(name = "event_type", nullable = false, length = 48)
    private String eventType;

    @Column(name = "summary", nullable = false, length = 500)
    private String summary;

    @Column(name = "rule_applied", nullable = false, length = 160)
    private String ruleApplied;

    @Column(name = "details_json", columnDefinition = "TEXT")
    private String detailsJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected DecisionEventEntity() {
    }

    public DecisionEventEntity(
            Long lotId,
            Long sessionId,
            String eventType,
            String summary,
            String ruleApplied,
            String detailsJson,
            Instant occurredAt) {
        this.lotId = lotId;
        this.sessionId = sessionId;
        this.eventType = eventType;
        this.summary = summary;
        this.ruleApplied = ruleApplied;
        this.detailsJson = detailsJson;
        this.occurredAt = occurredAt;
    }

    public Long getId() {
        return id;
    }

    public Long getLotId() {
        return lotId;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getSummary() {
        return summary;
    }

    public String getRuleApplied() {
        return ruleApplied;
    }

    public String getDetailsJson() {
        return detailsJson;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
