package pk.edu.nust.mcs.parking.domain.util;

import java.util.List;
import java.util.function.Function;

/**
 * Immutable generic pagination slice for query results.
 *
 * @param <T> element type carried by this page
 */
// SC:GENERICS - parameterized page wrapper reusable across domain and query projections
// SC:IMMUTABLE - record with defensively copied unmodifiable item list
public record PageResult<T>(List<T> items, int page, int size, long totalElements) {

    /**
     * requires: items non-null, page &gt;= 0, size &gt; 0, totalElements &gt;= 0
     * effects:  defensively copies {@code items} and validates pagination bounds
     */
    public PageResult {
        // SC:PRECOND - guard invalid page bounds or null items list
        if (items == null) {
            throw new IllegalArgumentException("items must not be null");
        }
        if (page < 0 || size <= 0 || totalElements < 0) {
            throw new IllegalArgumentException("invalid pagination bounds");
        }
        // SC:REP-EXPOSURE - copy isolates internal slice from external list mutations
        items = List.copyOf(items);
    }

    /**
     * requires: none
     * effects:  returns total number of pages (&gt;= 0)
     */
    // SC:SPEC - explicit total-pages calculation contract
    public int totalPages() {
        if (totalElements == 0) {
            return 0;
        }
        long pages = (totalElements + size - 1L) / size;
        // SC:CAST-NARROW - Math.toIntExact fails loudly on int overflow
        return Math.toIntExact(pages);
    }

    /**
     * requires: none
     * effects:  returns true iff a subsequent page exists after {@code page}
     */
    public boolean hasNext() {
        // SC:CAST-WIDEN - widen page + 1 to long before multiplying by size to prevent overflow
        return (long) (page + 1) * size < totalElements;
    }

    /**
     * requires: mapper is non-null
     * effects:  transforms each item using {@code mapper} while preserving pagination metadata
     */
    // SC:STREAMS - transforms page elements declaratively
    public <R> PageResult<R> map(Function<? super T, ? extends R> mapper) {
        if (mapper == null) {
            throw new IllegalArgumentException("mapper must not be null");
        }
        List<R> mapped = items.stream().<R>map(mapper).toList();
        return new PageResult<>(mapped, page, size, totalElements);
    }
}
