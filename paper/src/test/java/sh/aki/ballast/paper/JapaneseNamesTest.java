package sh.aki.ballast.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JapaneseNamesTest {

    private static JapaneseNames names() {
        Map<String, String> picked = JapaneseNames.pick(JsonParser.parseString("""
                {"block.minecraft.oak_log": "オークの原木", "block.minecraft.wheat": "小麦の作物",
                 "item.minecraft.wheat": "小麦", "item.minecraft.diamond": "ダイヤモンド",
                 "item.minecraft.potion.effect.water": "水入り瓶", "gui.done": "完了"}""").getAsJsonObject());
        assertEquals(List.of("diamond", "oak_log", "wheat"), List.copyOf(picked.keySet()));
        JapaneseNames n = new JapaneseNames();
        n.use(new Gson().toJsonTree(picked).getAsJsonObject());
        return n;
    }

    @Test
    void namesItemsForJapaneseReadersOnly() {
        assertEquals("オークの原木", names().of("oak_log", "Oak Log", "ja"));
        assertEquals("小麦", names().of("wheat", "Wheat", "ja"));
        assertEquals("Oak Log", names().of("oak_log", "Oak Log", "en"));
        assertEquals("My Log", names().of("oak_log", "My Log", "ja"));
        assertEquals("Stone", names().of("stone", "Stone", "ja"));
    }

    @Test
    void findsKindsByJapaneseName() {
        assertEquals(List.of("diamond"), names().matching("ダイヤ"));
        assertEquals(List.of("diamond"), names().matching("ﾀﾞｲﾔ"));
        assertEquals(List.of(), names().matching(" "));
    }
}
