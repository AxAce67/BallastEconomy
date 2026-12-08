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
}
