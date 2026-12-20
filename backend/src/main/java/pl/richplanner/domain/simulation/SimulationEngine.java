package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.tax.TaxCalculator;
import pl.richplanner.domain.tax.WithdrawalResult;

/**
 * Deterministic monthly wealth simulation.
 *
 * <p>Order of operations in every month {@code m = 1..N}:
 * <ol>
 *   <li>The contribution is added at the start of the month (indexed once a year, rounded to money). A life event
 *       changing the contribution takes effect first; one-off deposits and then withdrawals follow.</li>
 *   <li>The balance grows by the monthly factor {@code (1 + annualReturn)^(1/12)}.</li>
 *   <li>The monthly cost {@code annualFee / 12} is deducted from the grown balance.</li>
 *   <li>The inflation deflator is advanced by {@code (1 + annualInflation)^(1/12)}; the real value is
 *       the nominal value divided by it. Inflation never touches the nominal return.</li>
 * </ol>
 * The balance is carried at the internal scale and rounded to money only when a point is reported.
 * Same input always gives the same output.
 */
public final class SimulationEngine {

    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    public SimulationResult run(SimulationParams p) {
        BigDecimal growthFactor = RateConverter.monthlyFactor(p.annualReturn());
        BigDecimal inflationFactor = RateConverter.monthlyFactor(p.annualInflation());
        BigDecimal monthlyFee = p.annualFee().divide(TWELVE, Rounding.INTERNAL_SCALE, Rounding.MODE);
        BigDecimal indexation = BigDecimal.ONE.add(p.annualContributionGrowth());

        BigDecimal balance = Rounding.internal(p.initialCapital());
        BigDecimal deflator = Rounding.internal(BigDecimal.ONE);
        BigDecimal contribution = Rounding.money(p.monthlyContribution());
        BigDecimal cumulative = Rounding.money(BigDecimal.ZERO);
        BigDecimal basis = Rounding.money(p.initialCostBasis());
        BigDecimal taxRate = p.taxModel().gainsTaxRate();
        List<AppliedEvent> applied = new ArrayList<>();

        List<MonthlyPoint> points = new ArrayList<>(p.horizonMonths() + 1);
        points.add(point(p, 0, Rounding.money(BigDecimal.ZERO), cumulative, balance, basis, deflator));

        for (int month = 1; month <= p.horizonMonths(); month++) {
            if (month > 1 && (month - 1) % 12 == 0) {
                contribution = Rounding.money(contribution.multiply(indexation));
            }
            for (LifeEvent event : p.events()) {
                if (event.month() == month && event.kind() == LifeEvent.Kind.CONTRIBUTION_CHANGE) {
                    contribution = Rounding.money(event.amount());
                }
            }
            balance = balance.add(contribution);
            cumulative = cumulative.add(contribution);
            basis = basis.add(contribution);
            for (LifeEvent event : p.events()) {
                if (event.month() == month && event.kind() == LifeEvent.Kind.DEPOSIT) {
                    BigDecimal amount = Rounding.money(event.amount());
                    balance = balance.add(amount);
                    cumulative = cumulative.add(amount);
                    basis = basis.add(amount);
                    applied.add(new AppliedEvent(month, p.startDate().plusMonths(month), event.kind(), amount, amount,
                            Rounding.money(BigDecimal.ZERO)));
                }
            }
            for (LifeEvent event : p.events()) {
                if (event.month() == month && event.kind() == LifeEvent.Kind.WITHDRAWAL) {
                    BigDecimal value = Rounding.money(balance);
                    BigDecimal requested = Rounding.money(event.amount());
                    BigDecimal gross = requested.min(value).max(Rounding.money(BigDecimal.ZERO));
                    BigDecimal tax = Rounding.money(BigDecimal.ZERO);
                    if (gross.signum() > 0) {
                        WithdrawalResult result = TaxCalculator.withdrawal(gross, value, basis, taxRate);
                        tax = result.tax();
                        BigDecimal removed = Rounding.money(
                                basis.multiply(gross).divide(value, Rounding.INTERNAL_SCALE, Rounding.MODE));
                        basis = basis.subtract(removed);
                        balance = balance.subtract(gross);
                        cumulative = cumulative.subtract(gross);
                    }
                    applied.add(new AppliedEvent(month, p.startDate().plusMonths(month), event.kind(), requested, gross, tax));
                }
            }
            balance = Rounding.internal(balance.multiply(growthFactor));
            balance = Rounding.internal(balance.subtract(balance.multiply(monthlyFee)));
            deflator = Rounding.internal(deflator.multiply(inflationFactor));
            points.add(point(p, month, contribution, cumulative, balance, basis, deflator));
        }
        return new SimulationResult(p, points, applied);
    }

    private static MonthlyPoint point(
            SimulationParams p,
            int month,
            BigDecimal contribution,
            BigDecimal cumulative,
            BigDecimal balance,
            BigDecimal costBasis,
            BigDecimal deflator) {
        BigDecimal nominal = Rounding.money(balance);
        BigDecimal real = Rounding.money(balance.divide(deflator, Rounding.INTERNAL_SCALE, Rounding.MODE));
        BigDecimal invested = Rounding.money(p.initialCapital()).add(cumulative);
        BigDecimal tax = TaxCalculator.fullLiquidationTax(nominal, costBasis, p.taxModel().gainsTaxRate());
        BigDecimal net = nominal.subtract(tax);
        BigDecimal netReal = Rounding.money(net.divide(deflator, Rounding.INTERNAL_SCALE, Rounding.MODE));
        return new MonthlyPoint(
                month,
                p.startDate().plusMonths(month),
                contribution,
                cumulative,
                invested,
                nominal,
                real,
                nominal.subtract(invested),
                costBasis,
                tax,
                net,
                netReal);
    }
}
