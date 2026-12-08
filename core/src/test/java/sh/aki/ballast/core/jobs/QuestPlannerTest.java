package sh.aki.ballast.core.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import sh.aki.ballast.core.Money;

class QuestPlannerTest {

    private static final Job MINER = new Job("miner", Map.of("en", "Miner"), "iron_pickaxe", 1500, Map.of(
            ActionType.BREAK, new Job.Rewards().add("stone", new Reward(1, 1)).add("coal_ore", new Reward(5, 1))
                    .add("*_ore", new Reward(10, 1)).add("diamond_ore", new Reward(100, 1))));
    private static final Job FISHER = new Job("fisher", Map.of("en", "Fisher"), "fishing_rod", 600, Map.of(
            ActionType.FISH, new Job.Rewards().add("cod", new Reward(20, 1))));
    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    @Test
    void sameInputsSameQuests() {
        var a = QuestPlanner.plan(ALICE, "d100", List.of(MINER, FISHER), 3, 0.25, 0.25, j -> 1000, 0);
        var b = QuestPlanner.plan(ALICE, "d100", List.of(FISHER, MINER), 3, 0.25, 0.25, j -> 1000, 0);
        assertEquals(a, b);
        assertEquals(3, a.size());
        var other = QuestPlanner.plan(UUID.randomUUID(), "d100", List.of(MINER, FISHER), 3, 0.25, 0.25, j -> 1000, 0);
        var otherDay = QuestPlanner.plan(ALICE, "d101", List.of(MINER, FISHER), 3, 0.25, 0.25, j -> 1000, 0);
        assertTrue(!a.equals(other) || !a.equals(otherDay));
    }

    @Test
    void asksForCommonThingsAsMuchAsTheTimeAllows() {
        for (int day = 0; day < 50; day++) {
            for (Quest q : QuestPlanner.plan(ALICE, "d" + day, List.of(MINER), 2, 0.25, 0.5, j -> 1000, 0)) {
                assertNotEquals("diamond_ore", q.target());
                assertNotEquals("*_ore", q.target());
                // 15 minutes of 1500 points an hour: 375 points.
                assertEquals(q.target().equals("stone") ? 380 : 75, q.needed());
                assertEquals(Money.of(500), q.reward());
            }
        }
        var fish = QuestPlanner.plan(ALICE, "w5", List.of(FISHER), 1, 1.5, 1, j -> 2000, 100).getFirst();
        assertEquals(45, fish.needed());
        assertEquals(100, fish.slot());
        assertEquals(Money.of(2000), fish.reward());
        assertTrue(fish.weekly());
        assertEquals(List.of(), QuestPlanner.plan(ALICE, "d1", List.of(), 3, 1, 1, j -> 1, 0));
    }

    @Test
    void patternsAndPeriods() {
        var q = new Quest(ALICE, "d1", 0, "miner", ActionType.BREAK, "*_ore", 3, 0, Money.of(1), false);
        assertTrue(q.matches("miner", ActionType.BREAK, "iron_ore"));
        assertTrue(!q.matches("miner", ActionType.BREAK, "stone"));
        assertTrue(!q.matches("fisher", ActionType.BREAK, "iron_ore"));
        assertTrue(!q.finished().matches("miner", ActionType.BREAK, "iron_ore"));
        // Day 0 (1970-01-01) was a Thursday; its week began on Monday the 29th of December, day -3.
        assertEquals("w0", Quest.week(0));
        assertEquals("w0", Quest.week(3));
        assertEquals("w1", Quest.week(4));
        assertEquals(-3, Quest.firstDay("w0"));
        assertEquals(4, Quest.firstDay(Quest.week(10)));
        assertEquals(25, QuestPlanner.tidy(21));
    }
}
