package sh.aki.ballast.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class WrapTest {

    private static List<String> plain(Component c) {
        return Wrap.lines(c).stream().map(PlainTextComponentSerializer.plainText()::serialize).toList();
    }

    @Test
    void shortLinesStayAsTheyAre() {
        Component line = Component.text("Price: ").append(Component.text("100", NamedTextColor.GOLD));
        assertEquals(List.of(line), Wrap.lines(line));
    }

    @Test
    void englishBreaksBetweenWords() {
        String text = "The highest bid when time runs out wins. 5% of it is kept as a fee. With no bids, the item comes back.";
        List<String> lines = plain(Component.text(text));
        assertEquals(text, String.join(" ", lines));
        assertTrue(lines.size() > 1 && lines.stream().allMatch(l -> l.length() <= 46), lines.toString());
    }

    @Test
    void japaneseNeverBeginsALineWithAFullStop() {
        String text = "あ".repeat(23) + "。" + "い".repeat(30);
        List<String> lines = plain(Component.text(text));
        assertEquals(text, String.join("", lines));
        assertTrue(lines.stream().noneMatch(l -> l.startsWith("。")), lines.toString());
    }

    @Test
    void coloursGoWithTheirText() {
        Component line = Component.text("word ".repeat(12), NamedTextColor.GRAY)
                .append(Component.text("last", NamedTextColor.GOLD));
        List<Component> lines = Wrap.lines(line);
        assertEquals(NamedTextColor.GRAY, lines.get(0).children().get(0).color());
        List<Component> end = lines.get(lines.size() - 1).children();
        assertEquals(NamedTextColor.GOLD, end.get(end.size() - 1).color());
    }

    @Test
    void namesOnlyTheGameKnowsAreLeftAlone() {
        Component line = Component.text("x ".repeat(40)).append(Component.translatable("item.minecraft.diamond"));
        assertEquals(List.of(line), Wrap.lines(line));
    }

    @Test
    void aWordLongerThanALineIsNotCut() {
        String word = "x".repeat(60);
        assertEquals(List.of("a", word, "b"), plain(Component.text("a " + word + " b")));
    }
}
