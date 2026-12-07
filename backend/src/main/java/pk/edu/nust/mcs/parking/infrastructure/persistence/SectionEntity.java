package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Persistence entity mapped to {@code section}.
 */
@Entity
@Table(
        name = "section",
        uniqueConstraints = @UniqueConstraint(name = "uq_section_lot_code", columnNames = {"lot_id", "code"})
)
public class SectionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lot_id", nullable = false)
    private ParkingLotEntity lot;

    @Column(name = "code", nullable = false, length = 16)
    private String code;

    protected SectionEntity() {
    }

    public SectionEntity(ParkingLotEntity lot, String code) {
        this.lot = lot;
        this.code = code;
    }

    public Long getId() {
        return id;
    }

    public ParkingLotEntity getLot() {
        return lot;
    }

    public void setLot(ParkingLotEntity lot) {
        this.lot = lot;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}
