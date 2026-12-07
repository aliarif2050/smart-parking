package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.AlertTopicUpdate;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;

/**
 * Manages operational/security alerts with unacknowledged deduplication and post-commit STOMP push.
 */
@Service
public class AlertService {

    private final AlertRepository alerts;
    private final ParkingLotRepository lots;
    private final EventPublisher eventPublisher;
    private final Clock clock;

    public AlertService(
            AlertRepository alerts,
            ParkingLotRepository lots,
            EventPublisher eventPublisher,
            Clock clock) {
        this.alerts = alerts;
        this.lots = lots;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    public record AlertView(
            long id,
            long lotId,
            String lotName,
            AlertType type,
            AlertSeverity severity,
            String message,
            Long sessionId,
            Instant createdAt,
            Instant acknowledgedAt,
            Long acknowledgedBy) {
    }

    /**
     * Raises an alert unless an identical unacknowledged alert already exists for the lot.
     */
    @Transactional
    public AlertView raiseIfAbsent(
            long lotId,
            AlertType type,
            AlertSeverity severity,
            String message,
            Long sessionId,
            Long eventId) {
        if (type == null || message == null || message.isBlank()) {
            throw new IllegalArgumentException("type and non-blank message are required");
        }
        ParkingLotEntity lot = lots.findById(lotId)
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + lotId));

        Optional<AlertEntity> existing = findExistingUnacknowledged(lotId, type, message, sessionId);
        if (existing.isPresent()) {
            return toView(existing.get(), lot.getName());
        }

        AlertSeverity effectiveSeverity = severity != null ? severity : type.defaultSeverity();
        Instant now = clock.instant();
        AlertEntity saved = alerts.save(new AlertEntity(
                lotId,
                type,
                effectiveSeverity,
                message,
                sessionId,
                now
        ));

        eventPublisher.publish(new ParkingEvent.AlertRaised(
                lotId, type, effectiveSeverity, message, sessionId, now
        ));
        eventPublisher.publishAlert(new AlertTopicUpdate(
                saved.getId(),
                lotId,
                lot.getName(),
                type,
                effectiveSeverity,
                message,
                sessionId,
                saved.getCreatedAt(),
                null,
                eventId
        ));
        return toView(saved, lot.getName());
    }

    @Transactional(readOnly = true)
    public List<AlertView> listAlerts(Long lotId, Boolean acknowledged, AlertType type) {
        Map<Long, String> lotNames = lots.findAll().stream()
                .collect(Collectors.toMap(ParkingLotEntity::getId, ParkingLotEntity::getName));
        // SC:STREAMS - filter alerts by optional query criteria and map to DTO views
        return alerts.findAllByOrderByCreatedAtDescIdDesc().stream()
                .filter(a -> lotId == null || a.getLotId().equals(lotId))
                .filter(a -> type == null || a.getType() == type)
                .filter(a -> acknowledged == null || (acknowledged ? a.getAcknowledgedAt() != null : a.getAcknowledgedAt() == null))
                .map(a -> toView(a, lotNames.getOrDefault(a.getLotId(), "Lot " + a.getLotId())))
                .toList();
    }

    @Transactional
    public AlertView acknowledge(long alertId, long userId) {
        AlertEntity alert = alerts.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert not found: " + alertId));
        String lotName = lots.findById(alert.getLotId())
                .map(ParkingLotEntity::getName)
                .orElse("Lot " + alert.getLotId());

        if (alert.getAcknowledgedAt() == null) {
            Instant now = clock.instant();
            alert.setAcknowledgedAt(now);
            alert.setAcknowledgedBy(userId);
            alert = alerts.save(alert);

            eventPublisher.publish(new ParkingEvent.AlertAcknowledged(
                    alert.getLotId(), alert.getId(), userId, now
            ));
            eventPublisher.publishAlert(new AlertTopicUpdate(
                    alert.getId(),
                    alert.getLotId(),
                    lotName,
                    alert.getType(),
                    alert.getSeverity(),
                    alert.getMessage(),
                    alert.getSessionId(),
                    alert.getCreatedAt(),
                    alert.getAcknowledgedAt(),
                    null
            ));
        }
        return toView(alert, lotName);
    }

    private Optional<AlertEntity> findExistingUnacknowledged(
            long lotId, AlertType type, String message, Long sessionId) {
        if (type == AlertType.LOT_FULL) {
            return alerts.findFirstByLotIdAndTypeAndAcknowledgedAtIsNull(lotId, type);
        }
        if (sessionId != null) {
            return alerts.findFirstByLotIdAndTypeAndSessionIdAndAcknowledgedAtIsNull(lotId, type, sessionId);
        }
        return alerts.findFirstByLotIdAndTypeAndSessionIdIsNullAndMessageAndAcknowledgedAtIsNull(
                lotId, type, message
        );
    }

    private static AlertView toView(AlertEntity entity, String lotName) {
        return new AlertView(
                entity.getId(),
                entity.getLotId(),
                lotName,
                entity.getType(),
                entity.getSeverity(),
                entity.getMessage(),
                entity.getSessionId(),
                entity.getCreatedAt(),
                entity.getAcknowledgedAt(),
                entity.getAcknowledgedBy()
        );
    }
}
