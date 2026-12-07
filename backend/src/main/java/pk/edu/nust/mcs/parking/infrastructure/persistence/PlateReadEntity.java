package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistence entity mapped to {@code plate_read}.
 */
@Entity
@Table(name = "plate_read")
public class PlateReadEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clip_id")
    private Long clipId;

    @Column(name = "t_ms", nullable = false)
    private long tMs;

    @Column(name = "crop_path", length = 500)
    private String cropPath;

    @Column(name = "gate", nullable = false, length = 64)
    private String gate;

    @Column(name = "raw_text", nullable = false, length = 64)
    private String rawText;

    @Column(name = "normalised", length = 16)
    private String normalised;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    @Column(name = "source", nullable = false, length = 24)
    private String source;

    @Column(name = "outcome", nullable = false, length = 32)
    private String outcome;

    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    protected PlateReadEntity() {
    }

    public PlateReadEntity(
            Long clipId,
            long tMs,
            String cropPath,
            String gate,
            String rawText,
            String normalised,
            double confidence,
            String source,
            String outcome,
            Instant capturedAt) {
        this.clipId = clipId;
        this.tMs = tMs;
        this.cropPath = cropPath;
        this.gate = gate;
        this.rawText = rawText;
        this.normalised = normalised;
        this.confidence = confidence;
        this.source = source;
        this.outcome = outcome;
        this.capturedAt = capturedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getClipId() {
        return clipId;
    }

    public long getTMs() {
        return tMs;
    }

    public String getCropPath() {
        return cropPath;
    }

    public String getGate() {
        return gate;
    }

    public String getRawText() {
        return rawText;
    }

    public String getNormalised() {
        return normalised;
    }

    public double getConfidence() {
        return confidence;
    }

    public String getSource() {
        return source;
    }

    public String getOutcome() {
        return outcome;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }
}
