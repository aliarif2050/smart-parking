package pk.edu.nust.mcs.parking.infrastructure.payment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;
import pk.edu.nust.mcs.parking.application.port.PaymentGateway;
import pk.edu.nust.mcs.parking.domain.money.Money;

/**
 * In-app sandbox {@link PaymentGateway} simulator supporting {@code APPROVE}, {@code DECLINE},
 * and {@code TIMEOUT} without ever collecting card numbers.
 */
@Component
public class SimulatedPaymentGateway implements PaymentGateway {

    // SC:POLY - interchangeable payment gateway adapter behind PaymentGateway port
    @Override
    public GatewayResponse charge(
            long sessionId,
            Money amount,
            PaymentMethod method,
            SimulatedOutcome outcome,
            String idempotencyKey) {
        if (amount == null || method == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("amount, method, and idempotencyKey are required");
        }
        SimulatedOutcome effective = outcome != null ? outcome : SimulatedOutcome.APPROVE;
        return switch (effective) {
            case APPROVE -> new GatewayResponse(
                    "SUCCEEDED",
                    "SIM-GW-" + shortHex(idempotencyKey),
                    "Payment approved"
            );
            case DECLINE -> new GatewayResponse(
                    "DECLINED",
                    "SIM-GW-DECLINED",
                    "Payment declined by simulated gateway; retry with a new attempt"
            );
            case TIMEOUT -> new GatewayResponse(
                    "TIMEOUT",
                    "SIM-GW-TIMEOUT",
                    "Simulated gateway timed out; retry with a new attempt"
            );
        };
    }

    private static String shortHex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest, 0, 3);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
