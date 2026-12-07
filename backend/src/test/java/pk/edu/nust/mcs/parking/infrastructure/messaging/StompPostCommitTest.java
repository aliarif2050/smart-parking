package pk.edu.nust.mcs.parking.infrastructure.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.AlertTopicUpdate;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.SlotTopicUpdate;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;

@SpringBootTest
@ActiveProfiles("demo")
class StompPostCommitTest {

    @MockitoBean
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private StompEventPublisher publisher;

    @Autowired
    private TransactionTemplate tx;

    @Test
    void suppressesStompBroadcastOnRollbackAndPublishesAfterCommit() {
        Instant now = Instant.parse("2026-11-15T11:30:00Z");
        SlotTopicUpdate slotUpdate = new SlotTopicUpdate(1L, 39, 1, 0, 0, now, List.of());
        AlertTopicUpdate alertUpdate = new AlertTopicUpdate(
                1L, 1L, "Saddar", AlertType.WRONG_SLOT, AlertSeverity.MEDIUM, "Test", null, now, null, 1L
        );

        // Rolled back transaction must NOT broadcast STOMP messages
        tx.executeWithoutResult(status -> {
            publisher.publishSlotUpdate(slotUpdate);
            publisher.publishAlert(alertUpdate);
            status.setRollbackOnly();
        });
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/lots/1/slots"), any(Object.class));
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/alerts"), any(Object.class));

        // Committed transaction MUST broadcast STOMP messages
        tx.executeWithoutResult(status -> {
            publisher.publishSlotUpdate(slotUpdate);
            publisher.publishAlert(alertUpdate);
        });
        verify(messagingTemplate).convertAndSend("/topic/lots/1/slots", slotUpdate);
        verify(messagingTemplate).convertAndSend("/topic/alerts", alertUpdate);
    }

    @Test
    void sendsImmediatelyWhenNoTransactionSynchronizationIsActive() {
        SimpMessagingTemplate localTemplate = mock(SimpMessagingTemplate.class);
        StompEventPublisher localPublisher = new StompEventPublisher(localTemplate);
        Instant now = Instant.parse("2026-11-15T11:30:00Z");
        SlotTopicUpdate update = new SlotTopicUpdate(1L, 40, 0, 0, 0, now, List.of());

        localPublisher.publishSlotUpdate(update);
        verify(localTemplate).convertAndSend("/topic/lots/1/slots", update);
    }
}
