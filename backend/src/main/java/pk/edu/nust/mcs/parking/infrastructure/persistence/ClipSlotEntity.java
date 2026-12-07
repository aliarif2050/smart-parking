package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Persistence entity mapped to {@code clip_slot}.
 */
@Entity
@Table(
        name = "clip_slot",
        uniqueConstraints = @UniqueConstraint(name = "uq_clip_slot", columnNames = {"clip_id", "slot_id"})
)
public class ClipSlotEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clip_id", nullable = false)
    private Long clipId;

    @Column(name = "slot_id", nullable = false)
    private Long slotId;

    @Column(name = "polygon", nullable = false, columnDefinition = "TEXT")
    private String polygon;

    protected ClipSlotEntity() {
    }

    public ClipSlotEntity(Long clipId, Long slotId, String polygon) {
        this.clipId = clipId;
        this.slotId = slotId;
        this.polygon = polygon;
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

    public String getPolygon() {
        return polygon;
    }

    public void setPolygon(String polygon) {
        this.polygon = polygon;
    }
}
