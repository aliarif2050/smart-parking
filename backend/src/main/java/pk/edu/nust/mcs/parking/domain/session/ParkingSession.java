package pk.edu.nust.mcs.parking.domain.session;

import java.time.Instant;
import java.util.Optional;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;

/**
 * Pure domain aggregate representing one vehicle visit from gate entry through exit payment.
 *
 * <p>AF(...) = a parking visit in {@code lotId} for optional {@code plate} and unique {@code ticketCode},
 * assigned to {@code assignedSlotId}, optionally parked at {@code actualSlotId}, in {@code status}.
 * RI: {@code lotId > 0}, {@code ticketCode} non-blank, {@code assignedSlotId > 0}, {@code entryAt != null},
 * {@code status != null}, {@code source} non-blank, {@code actualSlotId == null || actualSlotId > 0},
 * {@code parkedAt == null || !parkedAt.isBefore(entryAt)}, {@code exitAt == null || !exitAt.isBefore(entryAt)}.
 * Safety from rep exposure: all fields are private and all exposed value types are immutable.
 */
// SC:AF-RI - documents ParkingSession abstraction function and rep invariant
public class ParkingSession {

    private final Long id;
    private final long lotId;
    private final PlateNumber plate;
    private final String ticketCode;
    private final long assignedSlotId;
    private Long actualSlotId;
    private final Long bookingId;
    private final Instant entryAt;
    private Instant parkedAt;
    private Instant exitAt;
    private SessionStatus status;
    private Money fee;
    private final String source;
    private final long version;

    /**
     * Reconstitution constructor for persistence mappers and subclasses.
     * Enforces representation invariants via {@link #checkRep()}.
     */
    protected ParkingSession(
            Long id,
            long lotId,
            PlateNumber plate,
            String ticketCode,
            long assignedSlotId,
            Long actualSlotId,
            Long bookingId,
            Instant entryAt,
            Instant parkedAt,
            Instant exitAt,
            SessionStatus status,
            Money fee,
            String source,
            long version) {
        this.id = id;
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
        this.fee = fee;
        this.source = source;
        this.version = version;
        checkRep();
    }

    /**
     * requires: lotId &gt; 0, ticketCode non-blank, assignedSlotId &gt; 0, entryAt non-null, source non-blank;
     *           plate and bookingId may be null
     * effects:  opens a new {@link SessionStatus#ACTIVE} session and checks the rep invariant
     */
    // SC:SPEC - explicit public factory contract for opening a parking session
    public static ParkingSession open(
            long lotId,
            PlateNumber plate,
            String ticketCode,
            long assignedSlotId,
            Long bookingId,
            Instant entryAt,
            String source) {
        // SC:PRECOND - reject invalid caller inputs with IllegalArgumentException
        if (lotId <= 0) {
            throw new IllegalArgumentException("lotId must be positive");
        }
        if (ticketCode == null || ticketCode.isBlank()) {
            throw new IllegalArgumentException("ticketCode must not be blank");
        }
        if (assignedSlotId <= 0) {
            throw new IllegalArgumentException("assignedSlotId must be positive");
        }
        if (bookingId != null && bookingId <= 0) {
            throw new IllegalArgumentException("bookingId must be positive when provided");
        }
        if (entryAt == null) {
            throw new IllegalArgumentException("entryAt must not be null");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source must not be blank");
        }
        return new ParkingSession(
                null,
                lotId,
                plate,
                ticketCode,
                assignedSlotId,
                null,
                bookingId,
                entryAt,
                null,
                null,
                SessionStatus.ACTIVE,
                null,
                source,
                0L
        );
    }

    /**
     * requires: lotId &gt; 0, ticketCode non-blank, assignedSlotId &gt; 0, entryAt and status non-null, source non-blank
     * effects:  reconstitutes a persisted {@link ParkingSession} from storage and enforces its rep invariant
     */
    // SC:SPEC - explicit reconstitution factory preserving private constructor invariants
    public static ParkingSession reconstitute(
            Long id,
            long lotId,
            PlateNumber plate,
            String ticketCode,
            long assignedSlotId,
            Long actualSlotId,
            Long bookingId,
            Instant entryAt,
            Instant parkedAt,
            Instant exitAt,
            SessionStatus status,
            Money fee,
            String source,
            long version) {
        return new ParkingSession(
                id,
                lotId,
                plate,
                ticketCode,
                assignedSlotId,
                actualSlotId,
                bookingId,
                entryAt,
                parkedAt,
                exitAt,
                status,
                fee,
                source,
                version
        );
    }

    /**
     * requires: none
     * effects:  asserts the representation invariant under {@code -ea}
     */
    // SC:CHECKREP - verifies internal state consistency after construction and every mutation
    protected final void checkRep() {
        // SC:ASSERT - detects impossible/corrupted internal session invariants under -ea (TC-30)
        assert lotId > 0 : "lotId must be positive: " + lotId;
        assert ticketCode != null && !ticketCode.isBlank() : "ticketCode must not be blank";
        assert assignedSlotId > 0 : "assignedSlotId must be positive: " + assignedSlotId;
        assert entryAt != null : "entryAt must not be null";
        assert status != null : "status must not be null";
        assert source != null && !source.isBlank() : "source must not be blank";
        assert actualSlotId == null || actualSlotId > 0 : "actualSlotId must be positive";
        assert parkedAt == null || !parkedAt.isBefore(entryAt) : "parkedAt before entryAt";
        assert exitAt == null || !exitAt.isBefore(entryAt) : "exitAt before entryAt";
    }

    /**
     * requires: next is non-null
     * effects:  advances {@code status} to {@code next} if {@link SessionStatus#canMoveTo} permits;
     *           otherwise throws {@link IllegalTransitionException}
     */
    public void transitionTo(SessionStatus next) {
        if (next == null) {
            throw new IllegalArgumentException("next status must not be null");
        }
        if (!status.canMoveTo(next)) {
            throw new IllegalTransitionException(status, next);
        }
        this.status = next;
        checkRep();
    }

    /**
     * requires: exitAt and calculatedFee are non-null, {@code !exitAt.isBefore(entryAt)}, and
     *           current status permits moving to {@link SessionStatus#AWAITING_PAYMENT}
     * effects:  records exit timestamp and fee, then transitions session to {@link SessionStatus#AWAITING_PAYMENT}
     */
    public void beginExit(Instant exitAt, Money calculatedFee) {
        if (exitAt == null || calculatedFee == null) {
            throw new IllegalArgumentException("exitAt and calculatedFee are required");
        }
        if (exitAt.isBefore(entryAt)) {
            throw new IllegalArgumentException("exitAt must not be before entryAt");
        }
        if (!status.canMoveTo(SessionStatus.AWAITING_PAYMENT)) {
            throw new IllegalTransitionException(status, SessionStatus.AWAITING_PAYMENT);
        }
        this.exitAt = exitAt;
        this.fee = calculatedFee;
        this.status = SessionStatus.AWAITING_PAYMENT;
        checkRep();
    }

    /**
     * requires: slotId &gt; 0, parkedAt is non-null and not before {@code entryAt}, status is {@code ACTIVE}
     * effects:  records the confirmed parked slot and timestamp (assigned or relocated)
     */
    public void markParked(long slotId, Instant parkedAt) {
        if (status != SessionStatus.ACTIVE) {
            throw new IllegalTransitionException("Cannot mark parked when session status is " + status);
        }
        if (slotId <= 0 || parkedAt == null || parkedAt.isBefore(entryAt)) {
            throw new IllegalArgumentException("valid positive slotId and parkedAt >= entryAt required");
        }
        this.actualSlotId = slotId;
        this.parkedAt = parkedAt;
        checkRep();
    }

    /**
     * requires: actualSlotId &gt; 0, parkedAt is non-null and not before {@code entryAt}, status is {@code ACTIVE}
     * effects:  relocates the vehicle to {@code actualSlotId} while keeping {@code assignedSlotId} for audit
     */
    public void relocateTo(long actualSlotId, Instant parkedAt) {
        markParked(actualSlotId, parkedAt);
    }

    /**
     * requires: none
     * effects:  returns true iff the vehicle parked in a slot different from {@code assignedSlotId}
     */
    public boolean isRelocated() {
        // SC:BOXING - Long actualSlotId is unboxed to long after explicit null guard
        return actualSlotId != null && actualSlotId != assignedSlotId;
    }

    /**
     * requires: none
     * effects:  returns true iff session is active and not yet confirmed parked in any slot
     */
    public boolean isUnparkedActive() {
        return status == SessionStatus.ACTIVE && actualSlotId == null;
    }

    /**
     * requires: none
     * effects:  returns persistence identifier, or null if not yet persisted
     */
    public Long id() {
        return id;
    }

    /**
     * requires: none
     * effects:  returns lot identifier
     */
    public long lotId() {
        return lotId;
    }

    /**
     * requires: none
     * effects:  returns normalised plate, or empty for anonymous QR ticket sessions
     */
    // SC:OPTIONAL - anonymous QR sessions have no plate
    public Optional<PlateNumber> findPlate() {
        return Optional.ofNullable(plate);
    }

    /**
     * requires: none
     * effects:  returns plate or null when anonymous QR ticket
     */
    public PlateNumber plate() {
        return plate;
    }

    /**
     * requires: none
     * effects:  returns unique ticket code
     */
    public String ticketCode() {
        return ticketCode;
    }

    /**
     * requires: none
     * effects:  returns initially assigned slot identifier
     */
    public long assignedSlotId() {
        return assignedSlotId;
    }

    /**
     * requires: none
     * effects:  returns observed/relocated slot identifier, or null if not yet parked
     */
    public Long actualSlotId() {
        return actualSlotId;
    }

    /**
     * requires: none
     * effects:  returns linked booking identifier, or null if walk-in session
     */
    public Long bookingId() {
        return bookingId;
    }

    /**
     * requires: none
     * effects:  returns entry timestamp
     */
    public Instant entryAt() {
        return entryAt;
    }

    /**
     * requires: none
     * effects:  returns parked confirmation timestamp, or null
     */
    public Instant parkedAt() {
        return parkedAt;
    }

    /**
     * requires: none
     * effects:  returns exit timestamp, or null
     */
    public Instant exitAt() {
        return exitAt;
    }

    /**
     * requires: none
     * effects:  returns current lifecycle status
     */
    public SessionStatus status() {
        return status;
    }

    /**
     * requires: none
     * effects:  returns calculated exit fee, or null before exit
     */
    public Money fee() {
        return fee;
    }

    /**
     * requires: none
     * effects:  returns capture source label (e.g., SIMULATED, MANUAL, REPLAY)
     */
    public String source() {
        return source;
    }

    /**
     * requires: none
     * effects:  returns optimistic lock version
     */
    public long version() {
        return version;
    }
}
