package sh.aki.ballast.paper;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;

/** Breaks long lines for item tooltips, which Minecraft never does itself: they would run off the screen. */
final class Wrap {

    /** In letters; Japanese ones count as two. */
    private static final int WIDTH = 46;
    /** What must not begin a line in Japanese. */
    private static final String NOT_FIRST = "。、）」！？ー％%,.)!?";

    private Wrap() {
    }

    private record Letter(int code, Style style) {
        int width() {
            return code < 0x1100 ? 1 : 2;
        }
    }

    static List<Component> lines(List<Component> lines) {
        return lines.stream().flatMap(line -> lines(line).stream()).toList();
    }

    static List<Component> lines(Component line) {
        List<Letter> letters = new ArrayList<>();
        // Names of items are only known to the player's game, so there is no telling how long those lines are.
        if (!read(line, Style.empty(), letters) || width(letters) <= WIDTH) {
            return List.of(line);
        }
        List<Component> out = new ArrayList<>();
        int start = 0;
        while (start < letters.size()) {
            int end = end(letters, start);
            out.add(write(letters.subList(start, end)));
            start = end;
            while (start < letters.size() && letters.get(start).code() == ' ') {
                start++;
            }
        }
        return out;
    }

    /** Where the line that begins at {@code start} ends: after a word, or between two Japanese letters. */
    private static int end(List<Letter> letters, int start) {
        int width = 0;
        int lastGood = -1;
        for (int i = start; i < letters.size(); i++) {
            Letter l = letters.get(i);
            boolean mayBreak = i > start && NOT_FIRST.indexOf(l.code()) < 0
                    && (l.code() == ' ' || l.width() == 2 || letters.get(i - 1).width() == 2);
            if (mayBreak) {
                lastGood = i;
            }
            width += l.width();
            if (width > WIDTH && lastGood > 0) {
                return lastGood;
            }
        }
        return letters.size();
    }

    private static int width(List<Letter> letters) {
        return letters.stream().mapToInt(Letter::width).sum();
    }

    /** False when there is something other than plain text in it. */
    private static boolean read(Component c, Style outer, List<Letter> into) {
        if (!(c instanceof TextComponent text)) {
            return false;
        }
        Style style = outer.merge(c.style());
        text.content().codePoints().forEach(code -> into.add(new Letter(code, style)));
        for (Component child : c.children()) {
            if (!read(child, style, into)) {
                return false;
            }
        }
        return true;
    }

    private static Component write(List<Letter> letters) {
        TextComponent.Builder out = Component.text();
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < letters.size(); i++) {
            Letter l = letters.get(i);
            run.appendCodePoint(l.code());
            if (i + 1 == letters.size() || !letters.get(i + 1).style().equals(l.style())) {
                out.append(Component.text(run.toString(), l.style()));
                run.setLength(0);
            }
        }
        return out.build();
    }
}
