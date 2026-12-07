package pk.edu.nust.mcs.parking.domain.occupancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.AskGuard;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.AutoRemappedByReId;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.AutoRemappedSingle;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.ConfirmedAssigned;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.UnknownVehicle;
import pk.edu.nust.mcs.parking.domain.occupancy.RelocationResolver.WaitingSession;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;

class OccupancyAndRelocationTest {

    @Test
    void occupiedFreeOccupiedDoesNotChangeState_TC11() {
        OccupancyDebouncer debouncer = new OccupancyDebouncer();
        assertThat(debouncer.threshold()).isEqualTo(3);
        assertThat(debouncer.isOccupied()).isFalse();

        assertThat(debouncer.observe(true)).isEmpty();
        assertThat(debouncer.pendingStreak()).isEqualTo(1);
        assertThat(debouncer.observe(false)).isEmpty();
        assertThat(debouncer.pendingStreak()).isZero();
        assertThat(debouncer.observe(true)).isEmpty();
        assertThat(debouncer.pendingStreak()).isEqualTo(1);
        assertThat(debouncer.isOccupied()).isFalse();
    }

    @Test
    void transitionsOnlyOnThreeIdenticalConsecutiveObservations() {
        OccupancyDebouncer debouncer = new OccupancyDebouncer();

        assertThat(debouncer.observe(7L, true)).isEmpty();
        assertThat(debouncer.observe(7L, true)).isEmpty();
        assertThat(debouncer.observe(7L, true)).contains(true);
        assertThat(debouncer.isOccupied(7L)).isTrue();
        assertThat(debouncer.pendingStreak(7L)).isZero();

        // Repeated identical observation emits no duplicate transition
        assertThat(debouncer.observe(7L, true)).isEmpty();

        // Flip back to FREE requires 3 consecutive false observations
        assertThat(debouncer.observe(7L, false)).isEmpty();
        assertThat(debouncer.observe(7L, false)).isEmpty();
        assertThat(debouncer.observe(7L, false)).contains(false);
        assertThat(debouncer.isOccupied(7L)).isFalse();

        // Separate slot remains isolated
        assertThat(debouncer.isOccupied(2L)).isFalse();
        assertThatThrownBy(() -> new OccupancyDebouncer(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void relocationResolverCoversSingleCarAssignedUnknownReIdAndGuardFallback() {
        RelocationResolver resolver = new RelocationResolver(0.70, 0.10);

        // No waiting sessions -> UNKNOWN_VEHICLE
        assertThat(resolver.resolve(2L, null, List.of()))
                .isEqualTo(new UnknownVehicle(2L));

        // Assigned to observed slot -> ConfirmedAssigned
        assertThat(resolver.resolve(7L, null, List.of(new WaitingSession(101L, 7L, null))))
                .isEqualTo(new ConfirmedAssigned(101L));

        // One waiting car in wrong slot -> auto-remap without fingerprint
        assertThat(resolver.resolve(2L, null, List.of(new WaitingSession(101L, 7L, null))))
                .isEqualTo(new AutoRemappedSingle(101L, 7L, 2L));

        // Two waiting cars, one clearly matches (TC-37)
        VehicleFingerprint seenCarA = new VehicleFingerprint(new float[]{1.0f, 0.0f, 0.0f});
        VehicleFingerprint carA = new VehicleFingerprint(new float[]{0.99f, 0.1f, 0.0f});
        VehicleFingerprint carB = new VehicleFingerprint(new float[]{0.0f, 1.0f, 0.0f});

        var reidWin = resolver.resolve(2L, seenCarA, List.of(
                new WaitingSession(101L, 7L, carA),
                new WaitingSession(102L, 8L, carB)
        ));
        assertThat(reidWin).isInstanceOf(AutoRemappedByReId.class);
        AutoRemappedByReId remapped = (AutoRemappedByReId) reidWin;
        assertThat(remapped.sessionId()).isEqualTo(101L);
        assertThat(remapped.previousSlotId()).isEqualTo(7L);
        assertThat(remapped.actualSlotId()).isEqualTo(2L);
        assertThat(remapped.score()).isGreaterThan(0.95);

        // Two look-alike cars -> AskGuard (TC-38)
        VehicleFingerprint lookAlikeB = new VehicleFingerprint(new float[]{0.98f, 0.12f, 0.0f});
        var guardResult = resolver.resolve(2L, seenCarA, List.of(
                new WaitingSession(101L, 7L, carA),
                new WaitingSession(102L, 8L, lookAlikeB)
        ));
        assertThat(guardResult).isInstanceOf(AskGuard.class);
        assertThat(((AskGuard) guardResult).candidateSessionIds()).containsExactly(101L, 102L);

        // Missing fingerprint among multiple waiting cars -> AskGuard
        assertThat(resolver.resolve(2L, null, List.of(
                new WaitingSession(101L, 7L, carA),
                new WaitingSession(102L, 8L, carB)
        ))).isInstanceOf(AskGuard.class);
    }
}
