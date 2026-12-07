package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * Persistence entity mapped to {@code vision_clip}.
 */
@Entity
@Table(
        name = "vision_clip",
        uniqueConstraints = @UniqueConstraint(name = "uq_clip_job_key", columnNames = {"job_id", "clip_key"})
)
public class VisionClipEntity {

    public enum ClipKind {
        ENTRY,
        EXIT,
        LOT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "clip_key", nullable = false, length = 40)
    private String clipKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 16)
    private ClipKind kind;

    @Column(name = "scenario_start", nullable = false)
    private Instant scenarioStart;

    @Column(name = "media_path", nullable = false, length = 500)
    private String mediaPath;

    protected VisionClipEntity() {
    }

    public VisionClipEntity(Long jobId, String clipKey, ClipKind kind, Instant scenarioStart, String mediaPath) {
        this.jobId = jobId;
        this.clipKey = clipKey;
        this.kind = kind;
        this.scenarioStart = scenarioStart;
        this.mediaPath = mediaPath;
    }

    public Long getId() {
        return id;
    }

    public Long getJobId() {
        return jobId;
    }

    public String getClipKey() {
        return clipKey;
    }

    public ClipKind getKind() {
        return kind;
    }

    public Instant getScenarioStart() {
        return scenarioStart;
    }

    public String getMediaPath() {
        return mediaPath;
    }

    public void setMediaPath(String mediaPath) {
        this.mediaPath = mediaPath;
    }
}
