package sh.aki.ballast.core;

import java.util.Objects;

/** How money is named and shown, and what new players start with. All from the config. */
public record Currency(String name, String symbol, String format, Money startingBalance) {

    public Currency {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(startingBalance, "startingBalance");
        if (!format.contains("{amount}")) {
            throw new IllegalArgumentException("currency format needs {amount}: " + format);
        }
    }

    /** E.g. 1500 with format "{symbol}{amount}" becomes "¥1,500". */
    public String format(Money money) {
        return format.replace("{amount}", String.format("%,d", money.amount()))
                .replace("{symbol}", symbol)
                .replace("{name}", name);
    }
}
