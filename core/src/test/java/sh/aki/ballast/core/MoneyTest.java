package sh.aki.ballast.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void addsAndSubtracts() {
        assertEquals(Money.of(150), Money.of(100).plus(Money.of(50)));
        assertEquals(Money.of(70), Money.of(100).minus(Money.of(30)));
    }

    @Test
    void neverGoesBelowZero() {
        assertFalse(Money.of(10).covers(Money.of(11)));
        assertThrows(IllegalArgumentException.class, () -> Money.of(10).minus(Money.of(11)));
        assertThrows(IllegalArgumentException.class, () -> Money.of(-1));
    }

    @Test
    void refusesToOverflow() {
        assertThrows(ArithmeticException.class, () -> Money.of(Long.MAX_VALUE).plus(Money.of(1)));
        assertTrue(Money.of(Long.MAX_VALUE).covers(Money.of(1)));
    }

    @Test
    void cutsRoundDownAndStayWithinTheWhole() {
        assertEquals(4, Money.cut(99, 0.05));
        assertEquals(0, Money.cut(19, 0.05));
        assertEquals(10, Money.cut(10, 1.5));
        assertEquals(0, Money.cut(10, -0.1));
    }

    @Test
    void decimalFee() {
        assertEquals(29, Money.cut(100, 0.29));
        assertEquals(28, Money.cut(99, 0.29));
        assertEquals(Long.MAX_VALUE / 2, Money.cut(Long.MAX_VALUE, 0.5));
    }
}
