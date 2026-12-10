package sh.aki.ballast.core;

import java.util.Locale;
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

    /** Like {@link #format(Money)}, with one decimal for amounts that are not whole (rewards per action). */
    public String format(double amount) {
        double rounded = Math.round(amount * 10) / 10.0;
        String text = rounded == Math.rint(rounded) ? String.format("%,d", (long) rounded)
                : String.format("%,.1f", rounded);
        return format.replace("{amount}", text).replace("{symbol}", symbol).replace("{name}", name);
    }

    /** Short, for scoreboards: 950 → "¥950", 12_345 → "¥12.3k", 4_500_000 → "¥4.5M". */
    public String formatShort(Money money) {
        long a = money.amount();
        String text;
        if (Math.abs(a) < 1000) {
            text = Long.toString(a);
        } else {
            String[] units = {"k", "M", "B", "T"};
            double v = a;
            int u = -1;
            while (Math.abs(v) >= 1000 && u < units.length - 1) {
                v /= 1000;
                u++;
            }
            double floored = Math.floor(v * 10) / 10;
            text = (floored == Math.rint(floored) ? Long.toString((long) floored)
                    : String.format(Locale.ROOT, "%.1f", floored)) + units[u];
        }
        return format.replace("{amount}", text).replace("{symbol}", symbol).replace("{name}", name);
    }

    /** E.g. 1500 with format "{symbol}{amount}" becomes "¥1,500". */
    public String format(Money money) {
        return format.replace("{amount}", String.format("%,d", money.amount()))
                .replace("{symbol}", symbol)
                .replace("{name}", name);
    }
}
