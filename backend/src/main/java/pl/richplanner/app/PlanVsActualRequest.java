package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * What to compare. Rates are fractions (0.07 = 7%).
 *
 * @param accountId            one account, or null for all accounts together
 * @param baselineDate         the real valuation the plan starts from; it must be a date of an import. Null means
 *                             the earliest one
 * @param monthlyContribution  what the plan assumed to be paid in each month
 * @param contributionGrowth   yearly indexation of that amount, default 0
 * @param annualReturn         the plan's yearly return (nominal, before costs)
 * @param annualFee            yearly costs, default 0
 */
public record PlanVsActualRequest(
        Long accountId,
        LocalDate baselineDate,
        BigDecimal monthlyContribution,
        BigDecimal contributionGrowth,
        BigDecimal annualReturn,
        BigDecimal annualFee) {}