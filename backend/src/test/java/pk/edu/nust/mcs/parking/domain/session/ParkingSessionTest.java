package pk.edu.nust.mcs.parking.domain.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;

class ParkingSessionTest {

    private static final Instant ENTRY = Instant.parse("2026-11-15T11:30:00Z");

    /** Test-only subclass intentionally passing an impossible state to checkRep() for TC-30. */
    private static final class BrokenInvariantSession extends ParkingSession {
        BrokenInvariantSession(Instant entryAt, Instant brokenExitAt) {
            super(1L, 1L, PlateNumber.of("ABC123"), "TKT-BROKEN", 1L,
                    null, null, entryAt, null, brokenExitAt,
                    SessionStatus.ACTIVE, null, "TEST", 0L);
        }
    }

    @Test
    void closedSessionMovedToActiveThrowsIllegalTransitionException_TC29() {
        ParkingSession session = ParkingSession.open(
                1L, PlateNumber.of("ABC123"), "TKT-101", 7L, null, ENTRY, "SIMULATED");

        assertThat(session.isUnparkedActive()).isTrue();
        assertThat(session.id()).isNull();
        assertThat(session.lotId()).isEqualTo(1L);
        assertThat(session.ticketCode()).isEqualTo("TKT-101");
        assertThat(session.assignedSlotId()).isEqualTo(7L);
        assertThat(session.entryAt()).isEqualTo(ENTRY);
        assertThat(session.source()).isEqualTo("SIMULATED");
        assertThat(session.version()).isZero();

        session.beginExit(ENTRY.plus(1, ChronoUnit.HOURS), Money.ofRupees(50));
        assertThat(session.status()).isEqualTo(SessionStatus.AWAITING_PAYMENT);
        assertThat(session.exitAt()).isEqualTo(ENTRY.plus(1, ChronoUnit.HOURS));
        assertThat(session.fee()).isEqualTo(Money.ofRupees(50));
        assertThat(session.isUnparkedActive()).isFalse();

        session.transitionTo(SessionStatus.CLOSED);
        assertThat(session.status()).isEqualTo(SessionStatus.CLOSED);

        assertThatThrownBy(() -> session.transitionTo(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> session.transitionTo(SessionStatus.ACTIVE))
                .isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> session.beginExit(ENTRY.plus(2, ChronoUnit.HOURS), Money.ofRupees(100)))
                .isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> session.relocateTo(2L, ENTRY.plus(5, ChronoUnit.MINUTES)))
                .isInstanceOf(IllegalTransitionException.class);

        ParkingSession active = ParkingSession.open(1L, PlateNumber.of("ABC123"), "TKT-102", 7L, null, ENTRY, "MANUAL");
        assertThatThrownBy(() -> active.beginExit(null, Money.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> active.beginExit(ENTRY.minusSeconds(1), Money.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> active.markParked(0L, ENTRY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> active.markParked(1L, ENTRY.minusSeconds(1))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void brokenInvariantInSubclassThrowsAssertionErrorUnderEa_TC30() {
        assertThat(ParkingSession.class.desiredAssertionStatus())
                .as("Surefire must run with -ea enabled for TC-30")
                .isTrue();

        assertThatThrownBy(() -> new BrokenInvariantSession(ENTRY, ENTRY.minusSeconds(1)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("exitAt before entryAt");
    }

    @Test
    void relocationAndAnonymousQrTicketSessionLifecycleWork() {
        ParkingSession session = ParkingSession.open(
                1L, null, "TKT-QR-9", 7L, 21L, ENTRY, "MANUAL");

        assertThat(session.findPlate()).isEmpty();
        assertThat(session.plate()).isNull();
        assertThat(session.bookingId()).isEqualTo(21L);
        assertThat(session.isRelocated()).isFalse();

        session.relocateTo(2L, ENTRY.plus(2, ChronoUnit.MINUTES));
        assertThat(session.actualSlotId()).isEqualTo(2L);
        assertThat(session.parkedAt()).isEqualTo(ENTRY.plus(2, ChronoUnit.MINUTES));
        assertThat(session.isRelocated()).isTrue();
        assertThat(session.isUnparkedActive()).isFalse();

        session.transitionTo(SessionStatus.CANCELLED);
        assertThat(session.status()).isEqualTo(SessionStatus.CANCELLED);
        assertThat(SessionStatus.CANCELLED.canMoveTo(SessionStatus.ACTIVE)).isFalse();
        assertThat(SessionStatus.ACTIVE.canMoveTo(null)).isFalse();
    }

    @Test
    void invalidPreconditionsAreRejectedWithIllegalArgumentException() {
        assertThatThrownBy(() -> ParkingSession.open(0L, null, "TKT", 1L, null, ENTRY, "MANUAL"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParkingSession.open(1L, null, " ", 1L, null, ENTRY, "MANUAL"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParkingSession.open(1L, null, "TKT", 0L, null, ENTRY, "MANUAL"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParkingSession.open(1L, null, "TKT", 1L, 0L, ENTRY, "MANUAL"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParkingSession.open(1L, null, "TKT", 1L, null, null, "MANUAL"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParkingSession.open(1L, null, "TKT", 1L, null, ENTRY, " "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
