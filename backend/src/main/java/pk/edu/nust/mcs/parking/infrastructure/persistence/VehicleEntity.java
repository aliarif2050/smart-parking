package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Persistence entity mapped to {@code vehicle}.
 */
@Entity
@Table(name = "vehicle")
public class VehicleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "plate", nullable = false, unique = true, length = 16)
    private String plate;

    @Column(name = "type", nullable = false, length = 32)
    private String type = "CAR";

    protected VehicleEntity() {
    }

    public VehicleEntity(Long userId, String plate, String type) {
        this.userId = userId;
        this.plate = plate;
        this.type = type != null ? type : "CAR";
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getPlate() {
        return plate;
    }

    public String getType() {
        return type;
    }
}
