package pl.richplanner.domain.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static pl.richplanner.domain.TestMoney.assertClose;
import static pl.richplanner.domain.TestMoney.assertMoney;
import static pl.richplanner.domain.TestMoney.bd;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.tax.TaxModel;

class SimulationEngineTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 20);
    private final SimulationEngine engine = new SimulationEngine();

    /** Future value of an initial amount plus start-of-month contributions at monthly growth g. */
    private static double futureValue(double initial, double contribution, double g, int months) {
        double gn = Math.pow(g, months);
        double annuity = g == 1.0 ? contribution * months : contribution * g * (gn - 1) / (g - 1);
        return initial * gn + annuity;
    }

    @Test
    void zeroReturnJustAccumulatesContributions() {
        var result = engine.run(SimulationParams.of(bd("5000"), bd("250"), bd("0"), bd("0"), 36, START));

        var last = result.finalPoint();
        assertMoney("14000", last.nominalValue());
        assertMoney("14000", last.totalInvested());
        assertMoney("9000", last.cumulativeContributions());
        assertMoney("0", last.growth());
        assertEquals(37, result.points().size());
    }

    @Test
    void pointsStartWithInitialCapitalAndStartDate() {
        var result = engine.run(SimulationParams.of(bd("12000"), bd("3500"), bd("0.07"), bd("0.025"), 12, START));

        var first = result.start();
        assertEquals(0, first.month());
        assertEquals(START, first.date());
        assertMoney("12000", first.nominalValue());
        assertMoney("12000", first.realValue());
        assertMoney("0", first.cumulativeContributions());
        assertEquals(START.plusMonths(12), result.finalPoint().date());
    }

    @Test
    void matchesClosedFormWithoutFee() {
        var params = SimulationParams.of(bd("10000"), bd("1000"), bd("0.07"), bd("0.02"), 120, START);

        var result = engine.run(params);

        double g = Math.pow(1.07, 1.0 / 12);
        assertClose(futureValue(10000, 1000, g, 120), result.finalPoint().nominalValue(), 0.01);
    }

    @Test
    void matchesClosedFormWithFee() {
        var params = SimulationParams.of(bd("10000"), bd("500"), bd("0.07"), bd("0.02"), 120, START)
                .withAnnualFee(bd("0.01"));

        var result = engine.run(params);

        double g = Math.pow(1.07, 1.0 / 12) * (1 - 0.01 / 12);
        assertClose(futureValue(10000, 500, g, 120), result.finalPoint().nominalValue(), 0.01);
    }

    @Test
    void oneYearAtSevenPercentGrowsByExactlySevenPercent() {
        var result = engine.run(SimulationParams.of(bd("10000"), bd("0"), bd("0.07"), bd("0"), 12, START));

        assertClose(10700.0, result.finalPoint().nominalValue(), 0.01);
    }

    @Test
    void realValueDeflatesByInflationExactlyOnce() {
        var result = engine.run(SimulationParams.of(bd("10000"), bd("0"), bd("0"), bd("0.025"), 12, START));

        assertMoney("10000", result.finalPoint().nominalValue());
        assertClose(10000 / 1.025, result.finalPoint().realValue(), 0.01);
    }

    @Test
    void realGrowthMatchesFisherRealReturn() {
        var result = engine.run(SimulationParams.of(bd("10000"), bd("0"), bd("0.07"), bd("0.025"), 12, START));

        var realRate = RateConverter.realFromNominal(bd("0.07"), bd("0.025"));
        assertClose(10000 * (1 + realRate.doubleValue()), result.finalPoint().realValue(), 0.01);
    }

    @Test
    void contributionIsIndexedOncePerYear() {
        var params = SimulationParams.of(bd("0"), bd("1000"), bd("0"), bd("0"), 24, START)
                .withAnnualContributionGrowth(bd("0.10"));

        var result = engine.run(params);

        assertMoney("1000", result.pointAt(12).contribution());
        assertMoney("1100", result.pointAt(13).contribution());
        assertMoney("25200", result.finalPoint().cumulativeContributions());
    }

    @Test
    void netValueSubtractsTaxOnGainOnly() {
        var params = SimulationParams.of(bd("10000"), bd("0"), bd("0.10"), bd("0"), 12, START)
                .withTaxModel(TaxModel.capitalGains(bd("0.19")));

        var last = engine.run(params).finalPoint();

        assertMoney("11000", last.nominalValue());
        assertMoney("190", last.taxIfLiquidated());
        assertMoney("10810", last.netValue());
    }

    @Test
    void costBasisCanDifferFromInitialCapital() {
        var params = SimulationParams.of(bd("15000"), bd("0"), bd("0"), bd("0"), 1, START)
                .withInitialCostBasis(bd("13000"))
                .withTaxModel(TaxModel.capitalGains(bd("0.19")));

        var last = engine.run(params).finalPoint();

        assertMoney("15000", last.totalInvested());
        assertMoney("13000", last.costBasis());
        assertMoney("380", last.taxIfLiquidated());
    }

    @Test
    void noTaxWhenValueIsBelowCostBasis() {
        var params = SimulationParams.of(bd("10000"), bd("0"), bd("-0.10"), bd("0"), 12, START)
                .withTaxModel(TaxModel.capitalGains(bd("0.19")));

        var last = engine.run(params).finalPoint();

        assertMoney("9000", last.nominalValue());
        assertMoney("0", last.taxIfLiquidated());
        assertMoney("9000", last.netValue());
    }

    @Test
    void sameInputGivesIdenticalOutput() {
        var params = SimulationParams.of(bd("12000"), bd("3500"), bd("0.07"), bd("0.025"), 300, START)
                .withAnnualFee(bd("0.002"));

        assertEquals(engine.run(params), engine.run(params));
    }

    @Test
    void rejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> SimulationParams.of(bd("-1"), bd("0"), bd("0.05"), bd("0.02"), 12, START));
        assertThrows(IllegalArgumentException.class,
                () -> SimulationParams.of(bd("0"), bd("0"), bd("0.05"), bd("0.02"), 0, START));
        assertThrows(IllegalArgumentException.class,
                () -> SimulationParams.of(bd("0"), bd("0"), bd("0.05"), bd("0.02"), 1201, START));
        assertThrows(IllegalArgumentException.class,
                () -> SimulationParams.of(bd("0"), bd("0"), bd("-1"), bd("0.02"), 12, START));
    }
}
