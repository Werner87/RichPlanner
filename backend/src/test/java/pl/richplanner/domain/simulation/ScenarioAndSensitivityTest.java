package pl.richplanner.domain.simulation;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static pl.richplanner.domain.TestMoney.assertClose;
import static pl.richplanner.domain.TestMoney.assertMoney;
import static pl.richplanner.domain.TestMoney.bd;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ScenarioAndSensitivityTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 20);
    private final SimulationEngine engine = new SimulationEngine();

    @Test
    void scenariosAreOrderedByReturn() {
        var params = SimulationParams.of(bd("12000"), bd("1000"), bd("0.07"), bd("0.025"), 240, START);
        var scenarios = new ReturnScenarios(bd("0.04"), bd("0.07"), bd("0.09"));

        var results = scenarios.run(engine, params);

        var conservative = results.conservative().finalPoint().nominalValue();
        var base = results.base().finalPoint().nominalValue();
        var optimistic = results.optimistic().finalPoint().nominalValue();
        assertTrue(conservative.compareTo(base) < 0);
        assertTrue(base.compareTo(optimistic) < 0);
    }

    @Test
    void rejectsMisorderedScenarioReturns() {
        assertThrows(IllegalArgumentException.class,
                () -> new ReturnScenarios(bd("0.08"), bd("0.07"), bd("0.09")));
    }

    @Test
    void contributionChangeImpactAtZeroReturnIsLinear() {
        var base = SimulationParams.of(bd("0"), bd("1000"), bd("0"), bd("0"), 24, START);

        var impact = new Sensitivity(engine).ofContributionChange(base, bd("1500"), ValueBasis.NOMINAL);

        assertMoney("24000", impact.baseFinal());
        assertMoney("36000", impact.variantFinal());
        assertMoney("12000", impact.difference());
    }

    @Test
    void returnChangeImpactOverOneYear() {
        var base = SimulationParams.of(bd("10000"), bd("0"), bd("0.05"), bd("0"), 12, START);

        var impact = new Sensitivity(engine).ofReturnChange(base, bd("0.07"), ValueBasis.NOMINAL);

        assertClose(10500.0, impact.baseFinal(), 0.01);
        assertClose(10700.0, impact.variantFinal(), 0.01);
        assertClose(200.0, impact.difference(), 0.02);
    }
}
