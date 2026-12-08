package sh.aki.ballast.core.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import sh.aki.ballast.core.Money;

class JobRulesTest {

    private static Job miner() {
        return new Job("miner", Map.of("en", "Miner", "ja", "採掘"), "iron_pickaxe", 600,
                Map.of(ActionType.BREAK, new Job.Rewards()
                        .add("diamond_ore", new Reward(40, 40))
                        .add("*_ore", new Reward(5, 5))
                        .add("stone", new Reward(1, 1))));
    }

    @Test
    void exactTargetsWinOverPatterns() {
        Job j = miner();
        assertEquals(40, j.reward(ActionType.BREAK, "diamond_ore").orElseThrow().points());
        assertEquals(5, j.reward(ActionType.BREAK, "deepslate_iron_ore").orElseThrow().points());
        assertTrue(j.reward(ActionType.BREAK, "dirt").isEmpty());
        assertTrue(j.reward(ActionType.KILL, "stone").isEmpty());
        assertEquals("採掘", j.name("ja"));
        assertEquals("Miner", j.name("de"));
    }

    @Test
    void levelsNeedMoreXpEachTimeAndStopAtTheTop() {
        Leveling l = new Leveling(3, 100, 1, 0.1);
        Membership m = new Membership("miner", 1, 0, true);
        assertEquals(1, m.addXp(150, l));
        assertEquals(2, m.level());
        assertEquals(50, m.xp(), 1e-9);
        assertEquals(1, m.addXp(500, l));
        assertEquals(3, m.level());
        assertEquals(300, m.xp(), 1e-9);
        assertEquals(1.2, l.bonus(3), 1e-9);
    }

    @Test
    void paceLetsANormalPlayerEarnInFullAndSlowsAFarm() {
        Pace pace = new Pace();
        long t = 1_000_000;
        // A normal pace: 10 points a minute against a cap of 20.
        double counted = 0;
        for (int i = 0; i < 10; i++) {
            counted += pace.admit(t + i * 6_000L, 1, 20);
        }
        assertEquals(10, counted, 1e-9);

        Pace farm = new Pace();
        double farmed = 0;
        for (int i = 0; i < 120; i++) {
            farmed += farm.admit(t + i * 500L, 1, 20);
        }
        // 20 in full, 100 more at a tenth.
        assertEquals(30, farmed, 1e-9);
    }

    @Test
    void roundingErrorsDoNotCostAWholeUnit() {
        Payroll payroll = new Payroll();
        UUID p = UUID.randomUUID();
        Membership m = new Membership("miner", 1, 0, true);
        // 51 points at 1000/1500 each is 34, which adds up to 33.999... in floating point.
        Job fast = new Job("fast", Map.of(), "stone", 1_000_000, Map.of());
        for (int i = 0; i < 51; i++) {
            payroll.add(p, fast, new Reward(1, 1), 1, 1000.0 / 1500, 9_000_000 + i * 2_000L);
        }
        assertEquals(Money.of(34), payroll.drain(null, (id, j) -> m).getFirst().money());
    }

    @Test
    void payrollPaysWholeMoneyAndKeepsTheFraction() {
        Payroll payroll = new Payroll();
        UUID p = UUID.randomUUID();
        Job job = miner();
        Membership m = new Membership("miner", 1, 0, true);
        long t = 5_000_000;
        payroll.add(p, job, new Reward(1, 1), 3, 0.5, t);
        Payout first = payroll.drain(null, (id, j) -> m).getFirst();
        assertEquals(Money.of(1), first.money());
        assertEquals(3, first.points(), 1e-9);
        assertEquals(1, first.minutes());

        payroll.add(p, job, new Reward(1, 1), 1, 0.5, t + 1000);
        assertEquals(Money.of(1), payroll.drain(null, (id, j) -> m).getFirst().money());
        assertTrue(payroll.drain(null, (id, j) -> m).isEmpty());
    }
}
