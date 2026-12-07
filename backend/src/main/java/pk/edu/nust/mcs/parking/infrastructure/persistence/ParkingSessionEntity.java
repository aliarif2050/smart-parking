package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;

/**
 * Persistence entity mapped to {@code parking_session} with optimistic locking {@code @Version}.
 */
@Entity
@Table(name = "parking_session")
public class ParkingSessionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "lot_id", nullable = false)
    private Long lotId;

    @Column(name = "plate", length = 16)
    private String plate;

    @Column(name = "ticket_code", nullable = false, unique = true, length = 64)
    private String ticketCode;

    @Column(name = "assigned_slot_id", nullable = false)
    private Long assignedSlotId;

    @Column(name = "actual_slot_id")
    private Long actualSlotId;

    @Column(name = "booking_id")
    private Long bookingId;

    @Column(name = "entry_at", nullable = false)
    private Instant entryAt;

    @Column(name = "parked_at")
    private Instant parkedAt;

    @Column(name = "exit_at")
    private Instant exitAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private SessionStatus status;

    @Column(name = "fee_paisa")
    private Long feePaisa;

    @Column(name = "source", nullable = false, length = 24)
    private String source;

    @Column(name = "replay_run_id")
    private Long replayRunId;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected ParkingSessionEntity() {
    }

    public ParkingSessionEntity(
            Long lotId,
            String plate,
            String ticketCode,
            Long assignedSlotId,
            Long actualSlotId,
            Long bookingId,
            Instant entryAt,
            Instant parkedAt,
            Instant exitAt,
            SessionStatus status,
            Long feePaisa,
            String source,
            Long replayRunId) {
        this.lotId = lotId;
        this.plate = plate;
        this.ticketCode = ticketCode;
        this.assignedSlotId = assignedSlotId;
        this.actualSlotId = actualSlotId;
        this.bookingId = bookingId;
        this.entryAt = entryAt;
        this.parkedAt = parkedAt;
        this.exitAt = exitAt;
        this.status = status;
        this.feePaisa = feePaisa;
        this.source = source;
        this.replayRunId = replayRunId;
    }

    public Long getId() {
        return id;
    }

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public String getPlate() {
        return plate;
    }

    public void setPlate(String plate) {
        this.plate = plate;
    }

    public String getTicketCode() {
        return ticketCode;
    }

    public void setTicketCode(String ticketCode) {
        this.ticketCode = ticketCode;
    }

    public Long getAssignedSlotId() {
        return assignedSlotId;
    }

    public void setAssignedSlotId(Long assignedSlotId) {
        this.assignedSlotId = assignedSlotId;
    }

    public Long getActualSlotId() {
        return actualSlotId;
    }

    public void setActualSlotId(Long actualSlotId) {
        this.actualSlotId = actualSlotId;
    }

    public Long getBookingId() {
        return bookingId;
    }

    public void setBookingId(Long bookingId) {
        this.bookingId = bookingId;
    }

    public Instant getEntryAt() {
        return entryAt;
    }

    public void setEntryAt(Instant entryAt) {
        this.entryAt = entryAt;
    }

    public Instant getParkedAt() {
        return parkedAt;
    }

    public void setParkedAt(Instant parkedAt) {
        this.parkedAt = parkedAt;
    }

    public Instant getExitAt() {
        return exitAt;
    }

    public void setExitAt(Instant exitAt) {
        this.exitAt = exitAt;
    }

    public SessionStatus getStatus() {
        return status;
    }

    public void setStatus(SessionStatus status) {
        this.status = status;
    }

    public Long getFeePaisa() {
        return feePaisa;
    }

    public void setFeePaisa(Long feePaisa) {
        this.feePaisa = feePaisa;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Long getReplayRunId() {
        return replayRunId;
    }

    public void setReplayRunId(Long replayRunId) {
        this.replayRunId = replayRunId;
    }

    public long getVersion() {
        return version;
    }
}
