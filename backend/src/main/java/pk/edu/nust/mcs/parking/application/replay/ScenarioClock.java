package pk.edu.nust.mcs.parking.application.replay;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe simulated {@link Clock} for deterministic scenario replay, plus thread-local
 * binding so application services receive simulated timestamps on replay worker threads while
 * live HTTP requests continue observing wall-clock UTC.
 */
// SC:INHERIT - extends java.time.Clock to substitute simulated replay time polymorphically
public class ScenarioClock extends Clock {

    private static final ThreadLocal<ScenarioClock> THREAD_CLOCK = new ThreadLocal<>();

    // SC:CONCURRENCY - lock-free AtomicReference coordinates reads from UI/polling threads with replay advances
    private final AtomicReference<Instant> current;
    private final ZoneId zone;

    public ScenarioClock(Instant initial) {
        this(initial, ZoneOffset.UTC);
    }

    public ScenarioClock(Instant initial, ZoneId zone) {
        this.current = new AtomicReference<>(Objects.requireNonNull(initial, "initial instant must not be null"));
        this.zone = Objects.requireNonNull(zone, "zone must not be null");
    }

    /**
     * Returns a delegating UTC {@link Clock} that honors any {@link ScenarioClock} bound to the
     * calling thread and otherwise falls back to {@link Clock#systemUTC()}.
     */
    public static Clock delegatingSystemUtcClock() {
        return new ThreadLocalDelegatingClock(ZoneOffset.UTC);
    }

    /** Binds {@code clock} to the current thread and returns an {@link AutoCloseable} guard to unbind it. */
    public static Scope bindCurrentThread(ScenarioClock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        ScenarioClock previous = THREAD_CLOCK.get();
        THREAD_CLOCK.set(clock);
        return () -> {
            if (previous != null) {
                THREAD_CLOCK.set(previous);
            } else {
                THREAD_CLOCK.remove();
            }
        };
    }

    /** Advances the clock monotonically to {@code target}. */
    public void advanceTo(Instant target) {
        Objects.requireNonNull(target, "target instant must not be null");
        current.accumulateAndGet(target, (prev, next) -> next.isAfter(prev) ? next : prev);
    }

    /** Resets the simulated instant (used when restarting a replay run). */
    public void resetTo(Instant target) {
        Objects.requireNonNull(target, "target instant must not be null");
        current.set(target);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId targetZone) {
        Objects.requireNonNull(targetZone, "zone must not be null");
        if (targetZone.equals(this.zone)) {
            return this;
        }
        return new ZoneView(this, targetZone);
    }

    @Override
    public Instant instant() {
        return current.get();
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private static final class ZoneView extends Clock {
        private final ScenarioClock delegate;
        private final ZoneId zone;

        private ZoneView(ScenarioClock delegate, ZoneId zone) {
            this.delegate = delegate;
            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId targetZone) {
            return delegate.withZone(targetZone);
        }

        @Override
        public Instant instant() {
            return delegate.instant();
        }
    }

    private static final class ThreadLocalDelegatingClock extends Clock {
        private final ZoneId zone;

        private ThreadLocalDelegatingClock(ZoneId zone) {
            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {
            ScenarioClock bound = THREAD_CLOCK.get();
            return bound != null && zone.equals(ZoneOffset.UTC) ? bound.getZone() : zone;
        }

        @Override
        public Clock withZone(ZoneId targetZone) {
            Objects.requireNonNull(targetZone, "zone must not be null");
            return targetZone.equals(this.zone) ? this : new ThreadLocalDelegatingClock(targetZone);
        }

        @Override
        public Instant instant() {
            ScenarioClock bound = THREAD_CLOCK.get();
            return bound != null ? bound.instant() : Clock.systemUTC().instant();
        }
    }
}
