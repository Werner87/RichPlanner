package pl.richplanner.app;

import java.math.BigDecimal;
import java.util.List;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.domain.simulation.LifeEvent;
import pl.richplanner.domain.simulation.ValueBasis;

/**
 * Everything the user can set for one simulation. Rates are fractions (0.07 = 7%) and null means "not set".
 * Required: {@code startMode}, {@code annualReturn}, {@code annualInflation} and {@code horizonMonths}.
 * {@code conservativeReturn} and {@code optimisticReturn} (both or neither) add two more scenarios.
 *
 * <p>{@code monthlyContribution} and {@code taxRate} are defaults. In PORTFOLIO mode each account may
 * override them (and its returns) in {@code accounts}; the result is the sum of the accounts.
 *
 * @param accounts        accounts that form the starting capital in PORTFOLIO mode, each with its own
 *                        settings; null or empty means all accounts with the defaults
 * @param initialCapital  starting capital in MANUAL mode
 * @param initialCostBasis what was paid for the starting capital (tax base); defaults to the capital
 * @param startDate       ISO date of the starting valuation in MANUAL mode; defaults to today
 * @param taxRate         flat rate on gains when value is withdrawn; defaults to 0
 * @param goalAmount      optional target for the total, checked on {@code goalBasis} (default NOMINAL)
 * @param withdrawalRate  optional yearly withdrawal as a share of the final portfolio
 * @param withdrawalAmount optional one-off withdrawal from the final portfolio, split by account value
 * @param events          life events (one-off deposits and withdrawals, changes of the monthly contribution) on
 *                        given dates; null means none
 */
public record SimulationRequest(
        StartMode startMode,
        List<AccountSettings> accounts,
        BigDecimal initialCapital,
        BigDecimal initialCostBasis,
        String startDate,
        BigDecimal monthlyContribution,
        BigDecimal annualContributionGrowth,
        BigDecimal annualReturn,
        BigDecimal conservativeReturn,
        BigDecimal optimisticReturn,
        BigDecimal annualInflation,
        BigDecimal annualFee,
        Integer horizonMonths,
        BigDecimal taxRate,
        BigDecimal goalAmount,
        ValueBasis goalBasis,
        BigDecimal withdrawalRate,
        BigDecimal withdrawalAmount,
        List<EventRequest> events) {

    /** Without life events. */
    public SimulationRequest(
            StartMode startMode,
            List<AccountSettings> accounts,
            BigDecimal initialCapital,
            BigDecimal initialCostBasis,
            String startDate,
            BigDecimal monthlyContribution,
            BigDecimal annualContributionGrowth,
            BigDecimal annualReturn,
            BigDecimal conservativeReturn,
            BigDecimal optimisticReturn,
            BigDecimal annualInflation,
            BigDecimal annualFee,
            Integer horizonMonths,
            BigDecimal taxRate,
            BigDecimal goalAmount,
            ValueBasis goalBasis,
            BigDecimal withdrawalRate,
            BigDecimal withdrawalAmount) {
        this(startMode, accounts, initialCapital, initialCostBasis, startDate, monthlyContribution,
                annualContributionGrowth, annualReturn, conservativeReturn, optimisticReturn, annualInflation, annualFee,
                horizonMonths, taxRate, goalAmount, goalBasis, withdrawalRate, withdrawalAmount, null);
    }

    /**
     * A life event on a date (ISO, only the month matters; it must be after the start date and within the horizon).
     * In PORTFOLIO mode {@code accountId} says which account it concerns; it may be null when only one account is
     * simulated. In MANUAL mode it is ignored.
     */
    public record EventRequest(Long accountId, String date, LifeEvent.Kind kind, BigDecimal amount) {}

    /**
     * One account's own assumptions. A null field falls back to the request's default.
     * Returns override the request's returns for this account only.
     */
    public record AccountSettings(
            Long accountId,
            BigDecimal monthlyContribution,
            BigDecimal taxRate,
            BigDecimal annualReturn,
            BigDecimal conservativeReturn,
            BigDecimal optimisticReturn) {}
}