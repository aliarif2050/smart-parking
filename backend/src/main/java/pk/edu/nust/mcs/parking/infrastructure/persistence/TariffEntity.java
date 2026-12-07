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
import java.time.LocalTime;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;

/**
 * Persistence entity mapped to {@code tariff}.
 */
@Entity
@Table(name = "tariff")
public class TariffEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lot_id", nullable = false)
    private ParkingLotEntity lot;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private TariffType type;

    @Column(name = "rate_paisa", nullable = false)
    private long ratePaisa;

    @Column(name = "peak_rate_paisa")
    private Long peakRatePaisa;

    @Column(name = "peak_start")
    private LocalTime peakStart;

    @Column(name = "peak_end")
    private LocalTime peakEnd;

    @Column(name = "grace_minutes", nullable = false)
    private int graceMinutes = 10;

    protected TariffEntity() {
    }

    public TariffEntity(
            ParkingLotEntity lot,
            TariffType type,
            long ratePaisa,
            Long peakRatePaisa,
            LocalTime peakStart,
            LocalTime peakEnd,
            int graceMinutes) {
        this.lot = lot;
        this.type = type;
        this.ratePaisa = ratePaisa;
        this.peakRatePaisa = peakRatePaisa;
        this.peakStart = peakStart;
        this.peakEnd = peakEnd;
        this.graceMinutes = graceMinutes;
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

    public TariffType getType() {
        return type;
    }

    public void setType(TariffType type) {
        this.type = type;
    }

    public long getRatePaisa() {
        return ratePaisa;
    }

    public void setRatePaisa(long ratePaisa) {
        this.ratePaisa = ratePaisa;
    }

    public Long getPeakRatePaisa() {
        return peakRatePaisa;
    }

    public void setPeakRatePaisa(Long peakRatePaisa) {
        this.peakRatePaisa = peakRatePaisa;
    }

    public LocalTime getPeakStart() {
        return peakStart;
    }

    public void setPeakStart(LocalTime peakStart) {
        this.peakStart = peakStart;
    }

    public LocalTime getPeakEnd() {
        return peakEnd;
    }

    public void setPeakEnd(LocalTime peakEnd) {
        this.peakEnd = peakEnd;
    }

    public int getGraceMinutes() {
        return graceMinutes;
    }

    public void setGraceMinutes(int graceMinutes) {
        this.graceMinutes = graceMinutes;
    }
}
