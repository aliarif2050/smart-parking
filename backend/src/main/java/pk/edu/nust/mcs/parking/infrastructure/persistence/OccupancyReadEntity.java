package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Persistence entity mapped to {@code occupancy_read}.
 */
@Entity
@Table(name = "occupancy_read")
public class OccupancyReadEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clip_id", nullable = false)
    private Long clipId;

    @Column(name = "slot_id", nullable = false)
    private Long slotId;

    @Column(name = "t_ms", nullable = false)
    private long tMs;

    @Column(name = "occupied", nullable = false)
    private boolean occupied;

    @Column(name = "coverage", nullable = false)
    private double coverage;

    @Column(name = "fingerprint")
    private byte[] fingerprint;

    protected OccupancyReadEntity() {
    }

    public OccupancyReadEntity(
            Long clipId,
            Long slotId,
            long tMs,
            boolean occupied,
            double coverage,
            byte[] fingerprint) {
        this.clipId = clipId;
        this.slotId = slotId;
        this.tMs = tMs;
        this.occupied = occupied;
        this.coverage = coverage;
        this.fingerprint = fingerprint;
    }

    public Long getId() {
        return id;
    }

    public Long getClipId() {
        return clipId;
    }

    public Long getSlotId() {
        return slotId;
    }

    public long getTMs() {
        return tMs;
    }

    public boolean isOccupied() {
        return occupied;
    }

    public double getCoverage() {
        return coverage;
    }

    public byte[] getFingerprint() {
        return fingerprint;
    }
}
