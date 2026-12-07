package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Persistence entity mapped to {@code flagged_plate}.
 */
@Entity
@Table(name = "flagged_plate")
public class FlaggedPlateEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "plate", nullable = false, unique = true, length = 16)
    private String plate;

    @Column(name = "reason", nullable = false, length = 255)
    private String reason;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected FlaggedPlateEntity() {
    }

    public FlaggedPlateEntity(String plate, String reason, boolean active) {
        this.plate = plate;
        this.reason = reason;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public String getPlate() {
        return plate;
    }

    public void setPlate(String plate) {
        this.plate = plate;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
