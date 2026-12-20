package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.util.Objects;

/** Editable Conservative / Base / Optimistic nominal annual returns. */
public record ReturnScenarios(BigDecimal conservative, BigDecimal base, BigDecimal optimistic) {

    public ReturnScenarios {
        Objects.requireNonNull(conservative, "conservative");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(optimistic, "optimistic");
        if (conservative.compareTo(base) > 0 || base.compareTo(optimistic) > 0) {
            throw new IllegalArgumentException("expected conservative <= base <= optimistic");
        }
    }

    /** Runs the three scenarios; every other parameter is taken from {@code params}. */
    public Results run(SimulationEngine engine, SimulationParams params) {
        return new Results(
                engine.run(params.withAnnualReturn(conservative)),
                engine.run(params.withAnnualReturn(base)),
                engine.run(params.withAnnualReturn(optimistic)));
    }

    public record Results(SimulationResult conservative, SimulationResult base, SimulationResult optimistic) {}
}
