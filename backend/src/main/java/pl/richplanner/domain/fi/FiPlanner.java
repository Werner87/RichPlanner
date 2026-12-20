package pl.richplanner.domain.fi;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;
import pl.richplanner.domain.Rounding;
import pl.richplanner.domain.simulation.GoalFinder;
import pl.richplanner.domain.simulation.MonthlyPoint;
import pl.richplanner.domain.simulation.SimulationEngine;
import pl.richplanner.domain.simulation.SimulationParams;
import pl.richplanner.domain.simulation.SimulationResult;
import pl.richplanner.domain.simulation.ValueBasis;
import pl.richplanner.domain.tax.TaxModel;

/**
 * Financial-independence arithmetic on top of the deterministic simulation engine.
 *
 * <p>Everything is expressed in today's money. The capital needed ({@link #fiNumber}) is a figure in today's
 * prices, and progress is measured against the simulated value in today's prices (the real, gross value), so
 * inflation is deducted exactly once, inside the engine. The tax on withdrawals is part of the capital needed
 * (as a gross-up), so the simulated value is compared gross.
 *
 * <p>The withdrawal rate is an assumption, not a guarantee: this is a snapshot rule of thumb and does not model
 * the order of returns or the depletion of the portfolio.
 */
public final class FiPlanner {

    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final BigDecimal MAX_TAX_DRAG = new BigDecimal("0.9");
    private static final BigDecimal PROBE_CAPITAL = new BigDecimal("100000");
    private static final BigDecimal PROBE_CONTRIBUTION = new BigDecimal("1000");

    /**
     * The assumptions that drive the simulated path. Rates are effective annual fractions.
     *
     * @param monthlyContribution amount added every month, indexed once a year by {@code contributionGrowth}
     */
    public record Assumptions(
            BigDecimal capital,
            BigDecimal monthlyContribution,
            BigDecimal contributionGrowth,
            BigDecimal annualReturn,
            BigDecimal inflation,
            BigDecimal fee,
            LocalDate startDate) {

        public Assumptions withMonthlyContribution(BigDecimal value) {
            return new Assumptions(capital, value, contributionGrowth, annualReturn, inflation, fee, startDate);
        }

        public Assumptions withAnnualReturn(BigDecimal value) {
            return new Assumptions(capital, monthlyContribution, contributionGrowth, value, inflation, fee, startDate);
        }
    }

    private final SimulationEngine engine = new SimulationEngine();

    /**
     * Capital needed to live on {@code monthlyExpenses} (net, in today's money) forever at the given withdrawal rate.
     * Withdrawals are grossed up for tax: a share of each withdrawal ({@code gainShare}) is gain and taxed at
     * {@code taxRate}, so {@code gross = net / (1 - taxRate * gainShare)}.
     */
    public static BigDecimal fiNumber(
            BigDecimal monthlyExpenses, BigDecimal withdrawalRate, BigDecimal taxRate, BigDecimal gainShare) {
        return Rounding.money(annualGrossWithdrawalExact(monthlyExpenses, taxRate, gainShare)
                .divide(requireRate(withdrawalRate), Rounding.INTERNAL_SCALE, Rounding.MODE));
    }

    /** Yearly withdrawal before tax that leaves {@code monthlyExpenses * 12} after tax. */
    public static BigDecimal annualGrossWithdrawal(BigDecimal monthlyExpenses, BigDecimal taxRate, BigDecimal gainShare) {
        return Rounding.money(annualGrossWithdrawalExact(monthlyExpenses, taxRate, gainShare));
    }

    /** The tax part of {@link #annualGrossWithdrawal}. */
    public static BigDecimal annualTax(BigDecimal monthlyExpenses, BigDecimal taxRate, BigDecimal gainShare) {
        return Rounding.money(annualGrossWithdrawalExact(monthlyExpenses, taxRate, gainShare)
                .multiply(taxRate).multiply(gainShare));
    }

    private static BigDecimal annualGrossWithdrawalExact(
            BigDecimal monthlyExpenses, BigDecimal taxRate, BigDecimal gainShare) {
        if (monthlyExpenses.signum() <= 0) {
            throw new IllegalArgumentException("monthlyExpenses must be positive");
        }
        BigDecimal drag = taxRate.multiply(gainShare);
        if (drag.signum() < 0 || drag.compareTo(MAX_TAX_DRAG) >= 0) {
            throw new IllegalArgumentException("tax drag must be within [0, 0.9)");
        }
        return monthlyExpenses.multiply(TWELVE).divide(BigDecimal.ONE.subtract(drag), Rounding.INTERNAL_SCALE, Rounding.MODE);
    }

    private static BigDecimal requireRate(BigDecimal withdrawalRate) {
        if (withdrawalRate.signum() <= 0) {
            throw new IllegalArgumentException("withdrawalRate must be positive");
        }
        return withdrawalRate;
    }

    /** The simulated path for the given number of months, no tax model (the figures compared are gross). */
    public SimulationResult path(Assumptions a, int months) {
        return engine.run(params(a.capital(), a.monthlyContribution(), a, months));
    }

    /** The first month whose value in today's money (gross) reaches the target, if any. */
    public static Optional<MonthlyPoint> reached(SimulationResult path, BigDecimal target) {
        return GoalFinder.firstReaching(path, target, ValueBasis.REAL);
    }

    /**
     * "Coast" capital: the amount that, left alone with no further contributions, grows to {@code fiNumber}
     * (in today's money) after {@code months}. Uses the engine, so returns, costs and inflation match the path.
     */
    public BigDecimal coastNumber(Assumptions a, BigDecimal fiNumber, int months) {
        BigDecimal finalReal = engine.run(params(PROBE_CAPITAL, BigDecimal.ZERO, a, months)).finalPoint().realValue();
        if (finalReal.signum() <= 0) {
            throw new IllegalStateException("probe simulation ended with no value");
        }
        BigDecimal factor = finalReal.divide(PROBE_CAPITAL, Rounding.INTERNAL_SCALE, Rounding.MODE);
        return Rounding.money(fiNumber.divide(factor, Rounding.INTERNAL_SCALE, Rounding.MODE));
    }

    /**
     * The smallest whole-zloty monthly contribution that reaches {@code fiNumber} (in today's money) after
     * {@code months}, starting from {@code a.capital()}. Empty if no contribution can do it.
     */
    public Optional<BigDecimal> requiredContribution(Assumptions a, BigDecimal fiNumber, int months) {
        BigDecimal atZero = finalReal(a, BigDecimal.ZERO, months);
        if (atZero.compareTo(fiNumber) >= 0) {
            return Optional.of(BigDecimal.ZERO.setScale(0));
        }
        BigDecimal atProbe = finalReal(a, PROBE_CONTRIBUTION, months);
        BigDecimal slope = atProbe.subtract(atZero).divide(PROBE_CONTRIBUTION, Rounding.INTERNAL_SCALE, Rounding.MODE);
        if (slope.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal contribution = fiNumber.subtract(atZero).divide(slope, 0, RoundingMode.CEILING);
        // The yearly rounding of the indexed contribution can leave a few cents short, so verify and nudge up.
        for (int i = 0; i < 5 && finalReal(a, contribution, months).compareTo(fiNumber) < 0; i++) {
            contribution = contribution.add(BigDecimal.ONE);
        }
        return Optional.of(contribution);
    }

    private BigDecimal finalReal(Assumptions a, BigDecimal contribution, int months) {
        return engine.run(params(a.capital(), contribution, a, months)).finalPoint().realValue();
    }

    private static SimulationParams params(BigDecimal capital, BigDecimal contribution, Assumptions a, int months) {
        return new SimulationParams(capital, capital, contribution, a.contributionGrowth(), a.annualReturn(),
                a.inflation(), a.fee(), months, a.startDate(), TaxModel.NONE);
    }
}
