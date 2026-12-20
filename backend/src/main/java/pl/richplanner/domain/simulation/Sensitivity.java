package pl.richplanner.domain.simulation;

import java.math.BigDecimal;

/** Measures how changing one input moves the final value. */
public final class Sensitivity {

    private final SimulationEngine engine;

    public Sensitivity(SimulationEngine engine) {
        this.engine = engine;
    }

    /** Final values of the base run and the variant, and their difference ({@code variant - base}). */
    public record Impact(BigDecimal baseFinal, BigDecimal variantFinal, BigDecimal difference) {}

    public Impact ofContributionChange(SimulationParams base, BigDecimal newMonthlyContribution, ValueBasis basis) {
        return compare(base, base.withMonthlyContribution(newMonthlyContribution), basis);
    }

    public Impact ofReturnChange(SimulationParams base, BigDecimal newAnnualReturn, ValueBasis basis) {
        return compare(base, base.withAnnualReturn(newAnnualReturn), basis);
    }

    private Impact compare(SimulationParams base, SimulationParams variant, ValueBasis basis) {
        BigDecimal baseFinal = basis.valueOf(engine.run(base).finalPoint());
        BigDecimal variantFinal = basis.valueOf(engine.run(variant).finalPoint());
        return new Impact(baseFinal, variantFinal, variantFinal.subtract(baseFinal));
    }
}
