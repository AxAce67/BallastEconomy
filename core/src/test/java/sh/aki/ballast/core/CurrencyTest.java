package sh.aki.ballast.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class CurrencyTest {

    private static Currency yen(String format) {
        return new Currency("円", "¥", format, Money.of(1000));
    }

    @Test
    void showsAmountsTheWayTheConfigSays() {
        assertEquals("¥1,500", yen("{symbol}{amount}").format(Money.of(1500)));
        assertEquals("1,500円", yen("{amount}{name}").format(Money.of(1500)));
        assertEquals("1,234,567 coins",
                new Currency("coins", "⛁", "{amount} {name}", Money.ZERO).format(Money.of(1234567)));
    }

    @Test
    void aFormatWithoutTheAmountIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> yen("{symbol}"));
    }

    @org.junit.jupiter.api.Test
    void shortAmountsForScoreboards() {
        Currency c = new Currency("円", "¥", "{symbol}{amount}", Money.of(0));
        org.junit.jupiter.api.Assertions.assertEquals("¥950", c.formatShort(Money.of(950)));
        org.junit.jupiter.api.Assertions.assertEquals("¥12.3k", c.formatShort(Money.of(12_399)));
        org.junit.jupiter.api.Assertions.assertEquals("¥5k", c.formatShort(Money.of(5_000)));
        org.junit.jupiter.api.Assertions.assertEquals("¥4.5M", c.formatShort(Money.of(4_500_000)));
    }
}
