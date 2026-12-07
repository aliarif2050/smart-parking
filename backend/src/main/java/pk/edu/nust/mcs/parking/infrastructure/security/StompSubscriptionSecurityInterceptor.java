package pk.edu.nust.mcs.parking.infrastructure.security;

import java.security.Principal;
import java.util.Set;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

/**
 * Enforces authentication and role checks on STOMP {@code CONNECT} and {@code SUBSCRIBE} frames
 * so protected lot, gate, alert, and replay topics are never readable by anonymous users or drivers.
 */
@Component
public class StompSubscriptionSecurityInterceptor implements ChannelInterceptor {

    private static final Set<String> STAFF_AUTHORITIES = Set.of("ROLE_GUARD", "ROLE_ADMIN");

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            requireAuthenticated(accessor.getUser());
        } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            Authentication auth = requireAuthenticated(accessor.getUser());
            String destination = accessor.getDestination();
            if (!isAllowedSubscription(destination, auth)) {
                throw new AccessDeniedException("Access denied for STOMP destination: " + destination);
            }
        }
        return message;
    }

    private static Authentication requireAuthenticated(Principal user) {
        if (!(user instanceof Authentication auth) || !auth.isAuthenticated()) {
            throw new AccessDeniedException("Authentication required for WebSocket access");
        }
        return auth;
    }

    private static boolean isAllowedSubscription(String destination, Authentication auth) {
        if (destination == null || destination.isBlank()) {
            return false;
        }
        boolean staffTopic = destination.equals("/topic/alerts")
                || destination.startsWith("/topic/lots/")
                || destination.startsWith("/topic/gates/")
                || destination.startsWith("/topic/replay/");
        if (!staffTopic) {
            return false;
        }
        for (GrantedAuthority authority : auth.getAuthorities()) {
            if (STAFF_AUTHORITIES.contains(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
