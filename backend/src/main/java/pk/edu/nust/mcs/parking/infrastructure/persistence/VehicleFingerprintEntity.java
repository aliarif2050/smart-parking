package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Persistence entity mapped to {@code vehicle_fingerprint}.
 */
@Entity
@Table(name = "vehicle_fingerprint")
public class VehicleFingerprintEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(name = "clip_id")
    private Long clipId;

    @Column(name = "vector", nullable = false)
    private byte[] vector;

    @Column(name = "model", nullable = false, length = 64)
    private String model;

    protected VehicleFingerprintEntity() {
    }

    public VehicleFingerprintEntity(Long sessionId, Long clipId, byte[] vector, String model) {
        this.sessionId = sessionId;
        this.clipId = clipId;
        this.vector = vector;
        this.model = model;
    }

    public Long getId() {
        return id;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public void setSessionId(Long sessionId) {
        this.sessionId = sessionId;
    }

    public Long getClipId() {
        return clipId;
    }

    public void setClipId(Long clipId) {
        this.clipId = clipId;
    }

    public byte[] getVector() {
        return vector;
    }

    public void setVector(byte[] vector) {
        this.vector = vector;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }
}
