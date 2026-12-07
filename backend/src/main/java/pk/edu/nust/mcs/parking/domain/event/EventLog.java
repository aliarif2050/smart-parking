package pk.edu.nust.mcs.parking.domain.event;

import java.util.ArrayList;
import java.util.List;

/**
 * Thread-safe, append-only generic event log supporting type-safe subtype queries.
 *
 * @param <E> base event type stored in this log
 */
// SC:GENERICS - parameterized container class with bounded query method
public final class EventLog<E> {

    private final List<E> events = new ArrayList<>();

    /**
     * requires: event is non-null
     * effects:  appends {@code event} atomically to the log
     */
    // SC:CONCURRENCY - monitor lock serializes concurrent appends and reads
    // SC:SPEC - thread-safe append contract
    public synchronized void add(E event) {
        // SC:PRECOND - reject null event entries
        if (event == null) {
            throw new IllegalArgumentException("event is required");
        }
        int before = events.size();
        events.add(event);
        // SC:ASSERT - postcondition: exactly one element was appended
        assert events.size() == before + 1 : "event count did not advance by 1";
    }

    /**
     * requires: type is non-null
     * effects:  returns an unmodifiable snapshot of all events assignable to {@code type}
     */
    // SC:GENERICS - bounded type parameter ensures T is a subtype of E
    public synchronized <T extends E> List<T> eventsOfType(Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        // SC:CAST-CHECKED - Class.cast converts dynamically with zero unchecked warnings
        return events.stream()
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
    }

    /**
     * requires: none
     * effects:  returns an unmodifiable snapshot of all recorded events in insertion order
     */
    // SC:REP-EXPOSURE - List.copyOf prevents callers mutating the internal backing list
    public synchronized List<E> snapshot() {
        return List.copyOf(events);
    }

    /**
     * requires: none
     * effects:  returns total number of recorded events
     */
    public synchronized int size() {
        return events.size();
    }
}
