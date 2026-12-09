package sh.aki.ballast.core.tuning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import sh.aki.ballast.core.jobs.JobStats;

class TunerTest {

    private final Rules rules = new Rules(0.05, 0.02, 0.15, 0.25, 4);
    private final Tuner tuner = new Tuner(rules, new Rules(0.05, 0.02, 0.15, 0.5, 3), 300);

    @Test
    void stepsAreSmallAndBounded() {
        assertEquals(1.05, rules.step(1.0, 2.0));
        assertEquals(0.95, rules.step(1.0, 0.1));
        assertEquals(1.02, rules.step(1.0, 1.02));
        assertEquals(4.0, rules.step(3.9, 10));
        assertEquals(0.25, rules.step(0.26, 0));
        assertEquals(0.2, rules.drift(1.0, 1.2), 1e-9);
        assertTrue(rules.isSettled(1.0, 1.019));
        assertFalse(rules.isSettled(1.0, 1.03));
        assertTrue(rules.isOff(1.0, 0.8));
    }

    @Test
    void readingsCompareWhatPlayersEarnWithThePlan() {
        // Miners earn 1500 points an hour against 1000 planned; farmers have too little play to judge.
        List<Reading> r = tuner.read(List.of(new JobStats("miner", 30_000, 15_000, 600),
                new JobStats("farmer", 1_000, 500, 60), new JobStats("gone", 1, 1, 1000)),
                Map.of("miner", 1000.0, "farmer", 800.0), 1000);
        assertEquals(3, r.size());
        assertEquals(1000.0 / 1500, r.get(0).desired(), 1e-9);
        assertFalse(r.get(1).enough());
        Reading land = r.get(2);
        assertEquals(Tuner.LAND, land.key());
        assertEquals(31_000 / (660 / 60.0), land.measured(), 1e-9);
        assertEquals(land.measured() / 1000, land.desired(), 1e-9);
    }

    @Test
    void autoValuesMoveFixedOnesAreOnlyReported() {
        List<Reading> r = List.of(new Reading("job.miner", 0.6, 1600, 1000, 900),
                new Reading("job.farmer", 1.01, 990, 1000, 900),
                new Reading("job.fisher", Double.NaN, 0, 1000, 10),
                new Reading(Tuner.LAND, 1.3, 1300, 1000, 1800));
        Tuner.Plan fixed = tuner.plan(r, Map.of());
        assertEquals(List.of(), fixed.changes());
        assertEquals(List.of("job.miner", Tuner.LAND), fixed.drifts().stream().map(Tuner.Drift::key).toList());
        assertFalse(fixed.settled());

        Map<String, Knob> auto = Map.of("job.miner", new Knob("job.miner", 1, Mode.AUTO, 0),
                "job.farmer", new Knob("job.farmer", 1, Mode.AUTO, 0),
                Tuner.LAND, new Knob(Tuner.LAND, 2, Mode.MANUAL, 0));
        Tuner.Plan p = tuner.plan(r, auto);
        assertEquals(2, p.changes().size());
        assertEquals(0.95, p.changes().get(0).after());
        assertEquals(1.01, p.changes().get(1).after());
        assertEquals(List.of(), p.drifts());
        assertFalse(p.settled());

        // Once everything on auto is close to where it should be, the economy has settled.
        Map<String, Knob> close = Map.of("job.miner", new Knob("job.miner", 0.61, Mode.AUTO, 0),
                "job.farmer", new Knob("job.farmer", 1.0, Mode.AUTO, 0));
        assertTrue(tuner.plan(r, close).settled());
    }

    @Test
    void feesFollowPrices() {
        Reading up = Tuner.fees(1.0, 0.05, 0.01, 2, 100, 30);
        assertEquals(1 + 0.08 / 7, up.desired(), 1e-9);
        assertEquals(5.0, up.measured(), 1e-9);
        assertEquals(1 - 0.08 / 7, Tuner.fees(1.0, -0.03, 0.01, 2, 100, 30).desired(), 1e-9);
        assertTrue(!Tuner.fees(1.0, 0.05, 0.01, 2, 10, 30).enough());
        assertTrue(!Tuner.fees(1.0, Double.NaN, 0.01, 2, 100, 30).enough());
        Tuner t = new Tuner(rules, rules, new Rules(0.05, 0.02, 0.15, 0.5, 3), 300);
        var plan = t.plan(List.of(up), Map.of("fees", new Knob("fees", 1.0, Mode.AUTO, 0)));
        assertEquals(1 + 0.08 / 7, plan.changes().getFirst().after(), 1e-4);
        assertTrue(plan.changes().getFirst().reason().startsWith("prices=5.00;"));
    }
}
