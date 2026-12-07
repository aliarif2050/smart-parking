package pk.edu.nust.mcs.parking.domain.event;

import java.time.Instant;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.booking.TimeWindow;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;

/**
 * Closed hierarchy of domain events published after state-changing parking operations.
 */
// SC:SEALED - sealed event hierarchy guarantees exhaustive handling across all domain event types
public sealed interface ParkingEvent permits
        ParkingEvent.VehicleEntered,
        ParkingEvent.VehicleExited,
        ParkingEvent.SlotChanged,
        ParkingEvent.WrongSlotRemapped,
        ParkingEvent.BookingConfirmed,
        ParkingEvent.AlertRaised,
        ParkingEvent.AlertAcknowledged {

    /**
     * requires: none
     * effects:  returns the parking lot identifier associated with this event
     */
    long lotId();

    /**
     * requires: none
     * effects:  returns UTC occurrence timestamp
     */
    Instant occurredAt();

    /**
     * requires: event is non-null
     * effects:  produces a concise single-line explanation of {@code event}
     */
    // SC:SEALED - exhaustive pattern-matching switch across all permitted ParkingEvent records
    static String describe(ParkingEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
        return switch (event) {
            case VehicleEntered e -> "ENTRY session " + e.sessionId()
                    + " (" + (e.plate() != null ? e.plate().value() : "QR") + ") -> slot " + e.assignedSlotId();
            case VehicleExited e -> "EXIT session " + e.sessionId()
                    + " (" + (e.plate() != null ? e.plate().value() : "QR") + ") fee " + e.fee();
            case SlotChanged e -> "SLOT " + e.slotId() + " -> " + e.newStatus();
            case WrongSlotRemapped e -> "WRONG_SLOT session " + e.sessionId()
                    + " moved " + e.previousSlotId() + " -> " + e.actualSlotId();
            case BookingConfirmed e -> "BOOKING " + e.bookingId()
                    + " slot " + e.slotId() + " for " + e.plate().value();
            case AlertRaised e -> "ALERT " + e.type() + " [" + e.severity() + "]: " + e.message();
            case AlertAcknowledged e -> "ALERT_ACK #" + e.alertId() + " by user " + e.acknowledgedByUserId();
        };
    }

    /** Vehicle admitted at entry gate and assigned a slot. */
    // SC:IMMUTABLE - event record safe to share across threads and STOMP publishers
    record VehicleEntered(long lotId, long sessionId, PlateNumber plate, long assignedSlotId, Instant occurredAt)
            implements ParkingEvent {
        /**
         * requires: lotId, sessionId, assignedSlotId &gt; 0; occurredAt non-null
         * effects:  validates and constructs {@link VehicleEntered}
         */
        public VehicleEntered {
            if (lotId <= 0 || sessionId <= 0 || assignedSlotId <= 0 || occurredAt == null) {
                throw new IllegalArgumentException("valid ids and occurredAt required");
            }
        }
    }

    /** Vehicle exited and fee settled (or zero within grace). */
    record VehicleExited(long lotId, long sessionId, PlateNumber plate, Money fee, Instant occurredAt)
            implements ParkingEvent {
        /**
         * requires: lotId, sessionId &gt; 0; fee and occurredAt non-null
         * effects:  validates and constructs {@link VehicleExited}
         */
        public VehicleExited {
            if (lotId <= 0 || sessionId <= 0 || fee == null || occurredAt == null) {
                throw new IllegalArgumentException("valid ids, fee, and occurredAt required");
            }
        }
    }

    /** Physical slot changed occupancy or reservation status. */
    record SlotChanged(long lotId, long slotId, SlotStatus newStatus, Long sessionId, Instant occurredAt)
            implements ParkingEvent {
        /**
         * requires: lotId, slotId &gt; 0; newStatus and occurredAt non-null
         * effects:  validates and constructs {@link SlotChanged}
         */
        public SlotChanged {
            if (lotId <= 0 || slotId <= 0 || newStatus == null || occurredAt == null) {
                throw new IllegalArgumentException("valid ids, newStatus, and occurredAt required");
            }
        }
    }

    /** Unparked vehicle remapped from its assigned slot to the slot where it actually parked. */
    record WrongSlotRemapped(
            long lotId,
            long sessionId,
            long previousSlotId,
            long actualSlotId,
            double similarityScore,
            Instant occurredAt) implements ParkingEvent {
        /**
         * requires: ids &gt; 0, similarityScore finite, occurredAt non-null
         * effects:  validates and constructs {@link WrongSlotRemapped}
         */
        public WrongSlotRemapped {
            if (lotId <= 0 || sessionId <= 0 || previousSlotId <= 0 || actualSlotId <= 0
                    || !Double.isFinite(similarityScore) || occurredAt == null) {
                throw new IllegalArgumentException("valid ids, finite score, and occurredAt required");
            }
        }
    }

    /** Advance slot reservation confirmed. */
    record BookingConfirmed(long lotId, long bookingId, long slotId, PlateNumber plate, TimeWindow window,
                            Instant occurredAt) implements ParkingEvent {
        /**
         * requires: ids &gt; 0; plate, window, and occurredAt non-null
         * effects:  validates and constructs {@link BookingConfirmed}
         */
        public BookingConfirmed {
            if (lotId <= 0 || bookingId <= 0 || slotId <= 0
                    || plate == null || window == null || occurredAt == null) {
                throw new IllegalArgumentException("valid ids, plate, window, and occurredAt required");
            }
        }
    }

    /** Operational or security alert raised for staff attention. */
    record AlertRaised(
            long lotId,
            AlertType type,
            AlertSeverity severity,
            String message,
            Long sessionId,
            Instant occurredAt) implements ParkingEvent {
        /**
         * requires: lotId &gt; 0; type, severity, non-blank message, and occurredAt non-null
         * effects:  validates and constructs {@link AlertRaised}
         */
        public AlertRaised {
            if (lotId <= 0 || type == null || severity == null
                    || message == null || message.isBlank() || occurredAt == null) {
                throw new IllegalArgumentException("valid lotId, type, severity, message, and occurredAt required");
            }
        }
    }

    /** Alert acknowledged by a guard or administrator. */
    record AlertAcknowledged(long lotId, long alertId, long acknowledgedByUserId, Instant occurredAt)
            implements ParkingEvent {
        /**
         * requires: ids &gt; 0 and occurredAt non-null
         * effects:  validates and constructs {@link AlertAcknowledged}
         */
        public AlertAcknowledged {
            if (lotId <= 0 || alertId <= 0 || acknowledgedByUserId <= 0 || occurredAt == null) {
                throw new IllegalArgumentException("valid ids and occurredAt required");
            }
        }
    }
}
