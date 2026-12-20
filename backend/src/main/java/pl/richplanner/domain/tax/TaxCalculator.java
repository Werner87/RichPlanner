package pl.richplanner.domain.tax;

import java.math.BigDecimal;
import pl.richplanner.domain.Rounding;

/** Stateless tax computations. Gross and net are always returned separately. */
public final class TaxCalculator {

    private TaxCalculator() {}

    /** Tax due if the whole portfolio were sold: {@code rate * max(0, value - costBasis)}. */
    public static BigDecimal fullLiquidationTax(BigDecimal value, BigDecimal costBasis, BigDecimal rate) {
        BigDecimal gain = value.subtract(costBasis);
        if (gain.signum() <= 0 || rate.signum() == 0) {
            return Rounding.money(BigDecimal.ZERO);
        }
        return Rounding.money(gain.multiply(rate));
    }

    /**
     * Tax on a partial withdrawal using the proportional method: the withdrawn amount carries the same
     * share of gain as the whole portfolio. This is a model approximation; actual per-lot taxation
     * may differ.
     *
     * @throws IllegalArgumentException if {@code gross} is negative or exceeds {@code portfolioValue}
     */
    public static WithdrawalResult withdrawal(
            BigDecimal gross, BigDecimal portfolioValue, BigDecimal costBasis, BigDecimal rate) {
        if (gross.signum() < 0 || portfolioValue.signum() < 0) {
            throw new IllegalArgumentException("gross and portfolioValue must be non-negative");
        }
        if (gross.compareTo(portfolioValue) > 0) {
            throw new IllegalArgumentException("withdrawal exceeds portfolio value");
        }
        BigDecimal grossMoney = Rounding.money(gross);
        BigDecimal gain = portfolioValue.subtract(costBasis);
        if (grossMoney.signum() == 0 || gain.signum() <= 0 || rate.signum() == 0) {
            return new WithdrawalResult(grossMoney, Rounding.money(BigDecimal.ZERO), grossMoney);
        }
        BigDecimal taxableGain = gross.multiply(gain).divide(portfolioValue, Rounding.INTERNAL_SCALE, Rounding.MODE);
        BigDecimal tax = Rounding.money(taxableGain.multiply(rate));
        return new WithdrawalResult(grossMoney, tax, grossMoney.subtract(tax));
    }
}
