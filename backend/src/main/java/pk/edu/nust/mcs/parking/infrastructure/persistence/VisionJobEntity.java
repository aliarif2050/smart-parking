package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistence entity mapped to {@code vision_job}.
 */
@Entity
@Table(name = "vision_job")
public class VisionJobEntity {

    public enum Status {
        DRAFT,
        EXPORTED,
        READY,
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_key", nullable = false, unique = true, length = 32)
    private String jobKey;

    @Column(name = "lot_id", nullable = false)
    private Long lotId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private Status status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "results_sha256", length = 64)
    private String resultsSha256;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "versions", columnDefinition = "TEXT")
    private String versions;

    protected VisionJobEntity() {
    }

    public VisionJobEntity(String jobKey, Long lotId, Status status, Long createdBy, Instant createdAt) {
        this.jobKey = jobKey;
        this.lotId = lotId;
        this.status = status;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getJobKey() {
        return jobKey;
    }

    public Long getLotId() {
        return lotId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getResultsSha256() {
        return resultsSha256;
    }

    public void setResultsSha256(String resultsSha256) {
        this.resultsSha256 = resultsSha256;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public String getVersions() {
        return versions;
    }

    public void setVersions(String versions) {
        this.versions = versions;
    }
}
