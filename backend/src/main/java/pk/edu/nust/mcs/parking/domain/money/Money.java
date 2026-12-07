package pk.edu.nust.mcs.parking.domain.money;

/**
 * An immutable, non-negative amount of Pakistani rupees stored as integer paisa.
 *
 * <p>AF(paisa) = the monetary amount paisa / 100 rupees.
 * RI: paisa &gt;= 0.
 * Safety from rep exposure: the only field is a private final primitive.
 */
// SC:AF-RI - documents abstraction function, rep invariant, and rep-exposure safety
// SC:IMMUTABLE - final class, private final primitive field, arithmetic returns new instances
public final class Money implements Comparable<Money> {

    public static final Money ZERO = new Money(0L);
    private final long paisa;

    private Money(long paisa) {
        this.paisa = paisa;
        checkRep();
    }

    // SC:CHECKREP - every construction path verifies the rep invariant
    private void checkRep() {
        // SC:ASSERT - public factories already reject negatives, so failure indicates an internal bug
        assert paisa >= 0 : "negative money: " + paisa;
    }

    /**
     * requires: paisa &gt;= 0
     * effects:  returns a {@link Money} representing {@code paisa} paisa;
     *           throws {@link IllegalArgumentException} if {@code paisa < 0}
     */
    // SC:SPEC - explicit requires/effects contract on public factory
    public static Money ofPaisa(long paisa) {
        // SC:PRECOND - public input may be invalid in production, so validate with exception
        if (paisa < 0) {
            throw new IllegalArgumentException("amount must not be negative");
        }
        return new Money(paisa);
    }

    /**
     * requires: rupees &gt;= 0
     * effects:  returns a {@link Money} representing {@code rupees * 100} paisa;
     *           throws {@link IllegalArgumentException} if {@code rupees < 0}
     */
    public static Money ofRupees(int rupees) {
        // SC:CAST-WIDEN - int is widened to long before multiplying so large rupee amounts cannot overflow
        return ofPaisa((long) rupees * 100);
    }

    /**
     * requires: other is non-null
     * effects:  returns a new {@link Money} whose paisa equals {@code this.paisa + other.paisa};
     *           throws {@link ArithmeticException} on long overflow
     */
    public Money plus(Money other) {
        if (other == null) {
            throw new IllegalArgumentException("other must not be null");
        }
        return new Money(Math.addExact(paisa, other.paisa));
    }

    /**
     * requires: count &gt;= 0
     * effects:  returns a new {@link Money} equal to {@code this * count};
     *           throws {@link IllegalArgumentException} if {@code count < 0}
     */
    public Money times(int count) {
        // SC:PRECOND - negative multipliers are rejected at boundary
        if (count < 0) {
            throw new IllegalArgumentException("count must not be negative");
        }
        return new Money(Math.multiplyExact(paisa, (long) count));
    }

    /**
     * requires: none
     * effects:  returns this amount in integer paisa (&gt;= 0)
     */
    public long paisa() {
        return paisa;
    }

    /**
     * requires: o is non-null
     * effects:  compares this amount numerically with {@code o} by paisa
     */
    // SC:COMPARE - total ordering consistent with equals
    @Override
    public int compareTo(Money o) {
        return Long.compare(paisa, o.paisa);
    }

    /**
     * requires: none
     * effects:  returns true iff {@code obj} is a {@link Money} with the same paisa value
     */
    // SC:EQUALS - value equality consistent with hashCode and compareTo
    @Override
    public boolean equals(Object obj) {
        // SC:CAST-DOWN - pattern instanceof tests and casts safely in one step
        return obj instanceof Money other && paisa == other.paisa;
    }

    /**
     * requires: none
     * effects:  returns hash code derived from {@code paisa}
     */
    @Override
    public int hashCode() {
        return Long.hashCode(paisa);
    }

    /**
     * requires: none
     * effects:  formats amount as {@code Rs <rupees>.<paisa>}
     */
    @Override
    public String toString() {
        return "Rs %d.%02d".formatted(paisa / 100, paisa % 100);
    }
}
