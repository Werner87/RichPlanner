package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import pl.richplanner.domain.tax.TaxModel;

/**
 * Inputs of one deterministic wealth simulation. All rates are effective annual fractions.
 *
 * @param initialCapital        value of the portfolio on {@code startDate}
 * @param initialCostBasis      what was actually paid in for {@code initialCapital}; used only for tax
 * @param monthlyContribution   amount added at the start of every month
 * @param annualContributionGrowth yearly indexation of the contribution (0 = flat)
 * @param annualReturn          expected nominal return before costs
 * @param annualInflation       assumed inflation, used only for the real value
 * @param annualFee             yearly cost charged on the balance, applied monthly as fee/12
 * @param horizonMonths         number of simulated months (1..{@value #MAX_HORIZON_MONTHS})
 * @param startDate             date the initial capital is valued on
 * @param taxModel              tax assumption used for the net figures
 * @param events                life events (deposits, withdrawals, contribution changes), at most {@value #MAX_EVENTS}
 */
public record SimulationParams(
        BigDecimal initialCapital,
        BigDecimal initialCostBasis,
        BigDecimal monthlyContribution,
        BigDecimal annualContributionGrowth,
        BigDecimal annualReturn,
        BigDecimal annualInflation,
        BigDecimal annualFee,
        int horizonMonths,
        LocalDate startDate,
        TaxModel taxModel,
        List<LifeEvent> events) {

    public static final int MAX_HORIZON_MONTHS = 1200;
    public static final int MAX_EVENTS = 50;

    /** Without life events. */
    public SimulationParams(
            BigDecimal initialCapital,
            BigDecimal initialCostBasis,
            BigDecimal monthlyContribution,
            BigDecimal annualContributionGrowth,
            BigDecimal annualReturn,
            BigDecimal annualInflation,
            BigDecimal annualFee,
            int horizonMonths,
            LocalDate startDate,
            TaxModel taxModel) {
        this(initialCapital, initialCostBasis, monthlyContribution, annualContributionGrowth, annualReturn,
                annualInflation, annualFee, horizonMonths, startDate, taxModel, List.of());
    }

    public SimulationParams {
        Objects.requireNonNull(initialCapital, "initialCapital");
        Objects.requireNonNull(initialCostBasis, "initialCostBasis");
        Objects.requireNonNull(monthlyContribution, "monthlyContribution");
        Objects.requireNonNull(annualContributionGrowth, "annualContributionGrowth");
        Objects.requireNonNull(annualReturn, "annualReturn");
        Objects.requireNonNull(annualInflation, "annualInflation");
        Objects.requireNonNull(annualFee, "annualFee");
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(taxModel, "taxModel");
        events = events == null ? List.of() : List.copyOf(events);
        if (initialCapital.signum() < 0) {
            throw new IllegalArgumentException("initialCapital must be non-negative");
        }
        if (initialCostBasis.signum() < 0) {
            throw new IllegalArgumentException("initialCostBasis must be non-negative");
        }
        if (monthlyContribution.signum() < 0) {
            throw new IllegalArgumentException("monthlyContribution must be non-negative");
        }
        requireAboveMinusOne(annualContributionGrowth, "annualContributionGrowth");
        requireAboveMinusOne(annualReturn, "annualReturn");
        requireAboveMinusOne(annualInflation, "annualInflation");
        if (annualFee.signum() < 0 || annualFee.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("annualFee must be within [0, 1)");
        }
        if (horizonMonths < 1 || horizonMonths > MAX_HORIZON_MONTHS) {
            throw new IllegalArgumentException("horizonMonths must be within [1, " + MAX_HORIZON_MONTHS + "]");
        }
        if (events.size() > MAX_EVENTS) {
            throw new IllegalArgumentException("at most " + MAX_EVENTS + " life events");
        }
        for (LifeEvent event : events) {
            if (event.month() > horizonMonths) {
                throw new IllegalArgumentException("life event after the end of the simulation");
            }
        }
    }

    /** Simple factory: cost basis equals initial capital, no indexation, no fee, no tax. */
    public static SimulationParams of(
            BigDecimal initialCapital,
            BigDecimal monthlyContribution,
            BigDecimal annualReturn,
            BigDecimal annualInflation,
            int horizonMonths,
            LocalDate startDate) {
        return new SimulationParams(
                initialCapital,
                initialCapital,
                monthlyContribution,
                BigDecimal.ZERO,
                annualReturn,
                annualInflation,
                BigDecimal.ZERO,
                horizonMonths,
                startDate,
                TaxModel.NONE);
    }

    public SimulationParams withInitialCostBasis(BigDecimal value) {
        return new SimulationParams(initialCapital, value, monthlyContribution, annualContributionGrowth,
                annualReturn, annualInflation, annualFee, horizonMonths, startDate, taxModel, events);
    }

    public SimulationParams withMonthlyContribution(BigDecimal value) {
        return new SimulationParams(initialCapital, initialCostBasis, value, annualContributionGrowth,
                annualReturn, annualInflation, annualFee, horizonMonths, startDate, taxModel, events);
    }

    public SimulationParams withAnnualContributionGrowth(BigDecimal value) {
        return new SimulationParams(initialCapital, initialCostBasis, monthlyContribution, value,
                annualReturn, annualInflation, annualFee, horizonMonths, startDate, taxModel, events);
    }

    public SimulationParams withAnnualReturn(BigDecimal value) {
        return new SimulationParams(initialCapital, initialCostBasis, monthlyContribution, annualContributionGrowth,
                value, annualInflation, annualFee, horizonMonths, startDate, taxModel, events);
    }

    public SimulationParams withAnnualFee(BigDecimal value) {
        return new SimulationParams(initialCapital, initialCostBasis, monthlyContribution, annualContributionGrowth,
                annualReturn, annualInflation, value, horizonMonths, startDate, taxModel, events);
    }

    public SimulationParams withHorizonMonths(int value) {
        return new SimulationParams(initialCapital, initialCostBasis, monthlyContribution, annualContributionGrowth,
                annualReturn, annualInflation, annualFee, value,
                startDate, taxModel, events.stream().filter(e -> e.month() <= value).toList());
    }

    public SimulationParams withTaxModel(TaxModel value) {
        return new SimulationParams(initialCapital, initialCostBasis, monthlyContribution, annualContributionGrowth,
                annualReturn, annualInflation, annualFee, horizonMonths, startDate, value, events);
    }

    public SimulationParams withEvents(List<LifeEvent> value) {
        return new SimulationParams(initialCapital, initialCostBasis, monthlyContribution, annualContributionGrowth,
                annualReturn, annualInflation, annualFee, horizonMonths, startDate, taxModel, value);
    }

    private static void requireAboveMinusOne(BigDecimal value, String name) {
        if (value.compareTo(BigDecimal.ONE.negate()) <= 0) {
            throw new IllegalArgumentException(name + " must be greater than -100%");
        }
    }
}
