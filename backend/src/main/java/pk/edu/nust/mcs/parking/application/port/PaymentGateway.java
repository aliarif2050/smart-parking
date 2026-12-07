package pk.edu.nust.mcs.parking.application.port;

import pk.edu.nust.mcs.parking.domain.money.Money;

/**
 * Output port isolating simulated or external payment processing from billing rules.
 */
public interface PaymentGateway {

    enum PaymentMethod {
        CARD_SIM,
        WALLET_SIM,
        CASH_GUARD
    }

    enum SimulatedOutcome {
        APPROVE,
        DECLINE,
        TIMEOUT
    }

    record GatewayResponse(String status, String gatewayRef, String message) {
    }

    GatewayResponse charge(
            long sessionId,
            Money amount,
            PaymentMethod method,
            SimulatedOutcome outcome,
            String idempotencyKey);
}
