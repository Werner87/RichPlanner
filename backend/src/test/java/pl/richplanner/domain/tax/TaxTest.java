package pl.richplanner.domain.tax;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static pl.richplanner.domain.TestMoney.assertMoney;
import static pl.richplanner.domain.TestMoney.bd;

import org.junit.jupiter.api.Test;

class TaxTest {

    @Test
    void fullLiquidationTaxesOnlyTheGain() {
        assertMoney("950", TaxCalculator.fullLiquidationTax(bd("20000"), bd("15000"), bd("0.19")));
    }

    @Test
    void noTaxOnLossOrAtZeroRate() {
        assertMoney("0", TaxCalculator.fullLiquidationTax(bd("9000"), bd("10000"), bd("0.19")));
        assertMoney("0", TaxCalculator.fullLiquidationTax(bd("20000"), bd("15000"), bd("0")));
    }

    @Test
    void partialWithdrawalCarriesProportionalGain() {
        var result = TaxCalculator.withdrawal(bd("10000"), bd("20000"), bd("15000"), bd("0.19"));

        assertMoney("10000", result.gross());
        assertMoney("475", result.tax());
        assertMoney("9525", result.net());
    }

    @Test
    void withdrawingEverythingEqualsFullLiquidation() {
        var result = TaxCalculator.withdrawal(bd("20000"), bd("20000"), bd("15000"), bd("0.19"));

        assertMoney("950", result.tax());
        assertMoney("19050", result.net());
    }

    @Test
    void rejectsWithdrawalAbovePortfolioValue() {
        assertThrows(IllegalArgumentException.class,
                () -> TaxCalculator.withdrawal(bd("20001"), bd("20000"), bd("15000"), bd("0.19")));
    }

    @Test
    void taxModelRejectsRateOutsideZeroToOne() {
        assertThrows(IllegalArgumentException.class, () -> TaxModel.capitalGains(bd("1.5")));
        assertThrows(IllegalArgumentException.class, () -> TaxModel.capitalGains(bd("-0.1")));
    }

    @Test
    void incomeProjectionShowsGrossAndNetPerYearAndMonth() {
        var income = IncomeCalculator.fromWithdrawalRate(bd("1000000"), bd("600000"), bd("0.04"), bd("0.19"));

        assertMoney("40000", income.annualGross());
        assertMoney("3040", income.annualTax());
        assertMoney("36960", income.annualNet());
        assertMoney("3333.33", income.monthlyGross());
        assertMoney("253.33", income.monthlyTax());
        assertMoney("3080", income.monthlyNet());
    }

    @Test
    void incomeProjectionWithoutTaxHasEqualGrossAndNet() {
        var income = IncomeCalculator.fromWithdrawalRate(bd("1000000"), bd("600000"), bd("0.04"), bd("0"));

        assertMoney("0", income.annualTax());
        assertMoney("40000", income.annualNet());
    }
}
