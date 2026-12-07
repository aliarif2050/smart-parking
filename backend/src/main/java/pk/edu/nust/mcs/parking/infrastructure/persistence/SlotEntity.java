package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;

/**
 * Persistence entity mapped to {@code slot} with optimistic locking {@code @Version}.
 */
@Entity
@Table(
        name = "slot",
        uniqueConstraints = @UniqueConstraint(name = "uq_slot_section_number", columnNames = {"section_id", "number"})
)
public class SlotEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "section_id", nullable = false)
    private SectionEntity section;

    @Column(name = "number", nullable = false)
    private int number;

    @Column(name = "distance_rank", nullable = false)
    private int distanceRank;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private SlotStatus status = SlotStatus.FREE;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected SlotEntity() {
    }

    public SlotEntity(SectionEntity section, int number, int distanceRank, SlotStatus status) {
        this.section = section;
        this.number = number;
        this.distanceRank = distanceRank;
        this.status = status;
    }

    /** Canonical compact slot label such as {@code S1-07}. */
    public String label() {
        return "%s-%02d".formatted(section.getCode(), number);
    }

    /** Human-readable gate display label such as {@code S1 - Slot 07}. */
    public String displayLabel() {
        return "%s - Slot %02d".formatted(section.getCode(), number);
    }

    public Long getId() {
        return id;
    }

    public SectionEntity getSection() {
        return section;
    }

    public void setSection(SectionEntity section) {
        this.section = section;
    }

    public int getNumber() {
        return number;
    }

    public void setNumber(int number) {
        this.number = number;
    }

    public int getDistanceRank() {
        return distanceRank;
    }

    public void setDistanceRank(int distanceRank) {
        this.distanceRank = distanceRank;
    }

    public SlotStatus getStatus() {
        return status;
    }

    public void setStatus(SlotStatus status) {
        this.status = status;
    }

    public long getVersion() {
        return version;
    }
}
