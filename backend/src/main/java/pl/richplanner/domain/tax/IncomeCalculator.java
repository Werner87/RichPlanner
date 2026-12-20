package pl.richplanner.domain.tax;

import java.math.BigDecimal;
import pl.richplanner.domain.Rounding;

/**
 * Turns a portfolio value into an annual and monthly income figure, gross and net.
 *
 * <p>This is a single-year snapshot at a chosen withdrawal rate. It does not model depletion of the
 * portfolio over time and the rate is an assumption, not a recommendation.
 */
public final class IncomeCalculator {

    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    private IncomeCalculator() {}

    public static IncomeProjection fromWithdrawalRate(
            BigDecimal portfolioValue, BigDecimal costBasis, BigDecimal annualWithdrawalRate, BigDecimal taxRate) {
        if (annualWithdrawalRate.signum() < 0 || annualWithdrawalRate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("annualWithdrawalRate must be within [0, 1]");
        }
        BigDecimal annualGross = Rounding.money(portfolioValue.multiply(annualWithdrawalRate));
        WithdrawalResult annual = TaxCalculator.withdrawal(annualGross, portfolioValue, costBasis, taxRate);
        return new IncomeProjection(
                annual.gross(),
                annual.tax(),
                annual.net(),
                monthly(annual.gross()),
                monthly(annual.tax()),
                monthly(annual.net()));
    }

    private static BigDecimal monthly(BigDecimal annual) {
        return annual.divide(TWELVE, Rounding.MONEY_SCALE, Rounding.MODE);
    }
}
