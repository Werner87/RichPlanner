package pl.richplanner.domain.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static pl.richplanner.domain.TestMoney.bd;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GoalFinderTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 20);
    private final SimulationEngine engine = new SimulationEngine();

    @Test
    void findsFirstMonthReachingTarget() {
        var result = engine.run(SimulationParams.of(bd("0"), bd("1000"), bd("0"), bd("0"), 24, START));

        var hit = GoalFinder.firstReaching(result, bd("5000"), ValueBasis.NOMINAL);

        assertTrue(hit.isPresent());
        assertEquals(5, hit.get().month());
        assertEquals(START.plusMonths(5), hit.get().date());
    }

    @Test
    void returnsEmptyWhenTargetIsOutOfReach() {
        var result = engine.run(SimulationParams.of(bd("0"), bd("1000"), bd("0"), bd("0"), 24, START));

        assertTrue(GoalFinder.firstReaching(result, bd("100000"), ValueBasis.NOMINAL).isEmpty());
    }

    @Test
    void realTargetIsReachedLaterThanNominalTarget() {
        var result = engine.run(SimulationParams.of(bd("0"), bd("1000"), bd("0.05"), bd("0.04"), 240, START));

        int nominalMonth = GoalFinder.firstReaching(result, bd("100000"), ValueBasis.NOMINAL).orElseThrow().month();
        int realMonth = GoalFinder.firstReaching(result, bd("100000"), ValueBasis.REAL).orElseThrow().month();

        assertTrue(realMonth > nominalMonth);
    }
}
