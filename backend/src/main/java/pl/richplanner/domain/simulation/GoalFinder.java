package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.util.Optional;

/** Finds when a simulation first reaches a capital target. */
public final class GoalFinder {

    private GoalFinder() {}

    /**
     * @return the first month (including month 0) whose value on the given basis is at least
     *         {@code target}, or empty if the target is not reached within the simulated horizon
     */
    public static Optional<MonthlyPoint> firstReaching(SimulationResult result, BigDecimal target, ValueBasis basis) {
        return result.points().stream()
                .filter(point -> basis.valueOf(point).compareTo(target) >= 0)
                .findFirst();
    }
}
