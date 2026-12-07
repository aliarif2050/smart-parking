package pk.edu.nust.mcs.parking.infrastructure.messaging;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.domain.event.EventLog;
import pk.edu.nust.mcs.parking.domain.event.ParkingEvent;

/**
 * Publishes domain events into an in-memory audit {@link EventLog} and broadcasts STOMP updates
 * strictly after the enclosing database transaction commits.
 */
@Component
public class StompEventPublisher implements EventPublisher {

    private final SimpMessagingTemplate messagingTemplate;
    private final EventLog<ParkingEvent> eventLog = new EventLog<>();

    public StompEventPublisher(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @Override
    public void publish(ParkingEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
        runAfterCommit(() -> eventLog.add(event));
    }

    @Override
    public void publishSlotUpdate(SlotTopicUpdate update) {
        if (update == null) {
            throw new IllegalArgumentException("slot update must not be null");
        }
        sendAfterCommit("/topic/lots/" + update.lotId() + "/slots", update);
    }

    @Override
    public void publishGateDisplay(GateDisplayUpdate update) {
        if (update == null) {
            throw new IllegalArgumentException("gate display update must not be null");
        }
        sendAfterCommit("/topic/gates/" + update.gateId() + "/display", update);
    }

    @Override
    public void publishAlert(AlertTopicUpdate update) {
        if (update == null) {
            throw new IllegalArgumentException("alert update must not be null");
        }
        sendAfterCommit("/topic/alerts", update);
    }

    @Override
    public void publishReplayTick(ReplayTickUpdate update) {
        if (update == null) {
            throw new IllegalArgumentException("replay tick update must not be null");
        }
        sendAfterCommit("/topic/replay/" + update.runId(), update);
    }

    public EventLog<ParkingEvent> eventLog() {
        return eventLog;
    }

    private void sendAfterCommit(String destination, Object payload) {
        runAfterCommit(() -> messagingTemplate.convertAndSend(destination, payload));
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
