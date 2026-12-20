package pl.richplanner.domain.simulation;

import java.util.List;

/** Full month-by-month outcome. {@code points} has {@code horizonMonths + 1} entries (month 0..N). */
public record SimulationResult(SimulationParams params, List<MonthlyPoint> points) {

    public SimulationResult {
        points = List.copyOf(points);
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
