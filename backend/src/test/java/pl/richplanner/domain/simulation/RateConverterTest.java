package pl.richplanner.domain.simulation;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static pl.richplanner.domain.TestMoney.assertClose;
import static pl.richplanner.domain.TestMoney.bd;

import org.junit.jupiter.api.Test;

class RateConverterTest {

    @Test
    void realFromNominalUsesFisherEquation() {
        assertClose(1.07 / 1.025 - 1, RateConverter.realFromNominal(bd("0.07"), bd("0.025")), 1e-12);
    }

    @Test
    void nominalAndRealRoundTrip() {
        var real = RateConverter.realFromNominal(bd("0.07"), bd("0.025"));
        assertClose(0.07, RateConverter.nominalFromReal(real, bd("0.025")), 1e-12);
    }

    @Test
    void monthlyFactorCompoundsBackToAnnualRate() {
        double factor = RateConverter.monthlyFactor(bd("0.07")).doubleValue();
        assertClose(1.07, bd(Double.toString(Math.pow(factor, 12))), 1e-9);
    }

    @Test
    void monthlyFactorForZeroRateIsOne() {
        assertClose(1.0, RateConverter.monthlyFactor(bd("0")), 0.0);
    }

    @Test
    void rejectsRateAtOrBelowMinusOneHundredPercent() {
        assertThrows(IllegalArgumentException.class, () -> RateConverter.monthlyFactor(bd("-1")));
        assertThrows(IllegalArgumentException.class, () -> RateConverter.realFromNominal(bd("0.05"), bd("-1")));
    }
}
