package pk.edu.nust.mcs.parking.domain.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void boundaryZeroAndPositiveCreationWorkCorrectly() {
        assertThat(Money.ZERO.paisa()).isZero();
        assertThat(Money.ofPaisa(0L)).isEqualTo(Money.ZERO);
        assertThat(Money.ofRupees(0)).isEqualTo(Money.ZERO);

        Money fifty = Money.ofRupees(50);
        assertThat(fifty.paisa()).isEqualTo(5_000L);
        assertThat(fifty.toString()).isEqualTo("Rs 50.00");
        assertThat(Money.ofPaisa(505L).toString()).isEqualTo("Rs 5.05");
    }

    @Test
    void wideningPreventsOverflowWhenConvertingLargeIntRupees() {
        Money maxIntRupees = Money.ofRupees(Integer.MAX_VALUE);
        assertThat(maxIntRupees.paisa()).isEqualTo((long) Integer.MAX_VALUE * 100L);
    }

    @Test
    void invalidNegativePreconditionsThrowIllegalArgumentException() {
        assertThatThrownBy(() -> Money.ofPaisa(-1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.ofRupees(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.ofRupees(10).times(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.ofRupees(10).plus(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void arithmeticAndComparisonAndEqualityFollowContracts() {
        Money a = Money.ofRupees(50);
        Money b = Money.ofRupees(80);
        Money sum = a.plus(b);

        assertThat(sum).isEqualTo(Money.ofRupees(130));
        assertThat(a.times(3)).isEqualTo(Money.ofRupees(150));
        assertThat(a).isLessThan(b);
        assertThat(a.compareTo(Money.ofPaisa(5_000L))).isZero();
        assertThat(a).isEqualTo(Money.ofPaisa(5_000L));
        assertThat(a.hashCode()).isEqualTo(Money.ofPaisa(5_000L).hashCode());
        assertThat(a.equals(null)).isFalse();
        assertThat(a.equals("Rs 50.00")).isFalse();

        assertThatThrownBy(() -> Money.ofPaisa(Long.MAX_VALUE).plus(Money.ofPaisa(1L)))
                .isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> Money.ofPaisa(Long.MAX_VALUE).times(2))
                .isInstanceOf(ArithmeticException.class);
    }
}
