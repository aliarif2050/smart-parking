package pk.edu.nust.mcs.parking.application.port;

import java.time.Instant;
import java.util.List;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;

/**
 * Output port for publishing domain events and post-commit live STOMP UI updates.
 */
public interface EventPublisher {

    void publish(ParkingEvent event);

    void publishSlotUpdate(SlotTopicUpdate update);

    void publishGateDisplay(GateDisplayUpdate update);

    void publishAlert(AlertTopicUpdate update);

    void publishReplayTick(ReplayTickUpdate update);

    record ChangedSlot(long slotId, String label, SlotStatus status, Long sessionId, String plate) {
    }

    record SlotTopicUpdate(
            long lotId,
            long freeCount,
            long reservedCount,
            long occupiedCount,
            long outOfServiceCount,
            Instant updatedAt,
            List<ChangedSlot> changedSlots) {
        public SlotTopicUpdate {
            changedSlots = changedSlots != null ? List.copyOf(changedSlots) : List.of();
        }
    }

    record GateDisplayUpdate(
            String gateId,
            long lotId,
            String status,
            String slotLabel,
            String sectionCode,
            Integer slotNumber,
            String maskedPlate,
            String ticketCode,
            Long feePaisa,
            String message,
            Instant scenarioTime,
            Long eventId) {
    }

    record AlertTopicUpdate(
            long id,
            long lotId,
            String lotName,
            AlertType type,
            AlertSeverity severity,
            String message,
            Long sessionId,
            Instant createdAt,
            Instant acknowledgedAt,
            Long eventId) {
    }

    record ReplayTickUpdate(
            long runId,
            long jobId,
            String clip,
            String clipKind,
            long positionMs,
            long durationMs,
            double speed,
            String state,
            Instant scenarioTime) {
    }
}
