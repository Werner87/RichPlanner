package pl.richplanner.domain.simulation;

import java.util.List;

/**
 * Full month-by-month outcome. {@code points} has {@code horizonMonths + 1} entries (month 0..N).
 * {@code appliedEvents} says what each life event did, in order of month.
 */
public record SimulationResult(SimulationParams params, List<MonthlyPoint> points, List<AppliedEvent> appliedEvents) {

    public SimulationResult {
        points = List.copyOf(points);
        appliedEvents = List.copyOf(appliedEvents);
    }

    public SimulationResult(SimulationParams params, List<MonthlyPoint> points) {
        this(params, points, List.of());
    }

    public MonthlyPoint start() {
        return points.get(0);
    }

    public MonthlyPoint finalPoint() {
        return points.get(points.size() - 1);
    }

    public MonthlyPoint pointAt(int month) {
        return points.get(month);
    }
}