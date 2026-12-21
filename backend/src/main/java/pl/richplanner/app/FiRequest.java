package pl.richplanner.app;

import java.math.BigDecimal;
import pl.richplanner.domain.scenario.StartMode;

/**
 * What the user sets for the financial-independence calculation. Rates are fractions (0.04 = 4%); null means
 * "not set" and falls back to the default noted below.
 *
 * @param capital         starting capital in MANUAL mode (in PORTFOLIO mode the net worth of all accounts)
 * @param monthlyExpenses what the user wants to spend each month after tax, in today's money (required)
 * @param withdrawalRate  yearly withdrawal as a share of the capital, 1-10% (required)
 * @param taxRate         tax on the gain part of a withdrawal, default 0 (for instance an IKE)
 * @param gainShare       share of a withdrawal that is gain, default 0.5 (the part that is taxed)
 * @param horizonYears    how far to look for the date of independence, default 40
 * @param currentAge      optional; turns the time to independence into an age
 * @param targetYears     optional; the user wants to be independent in this many years (coast figure and the
 *                        monthly contribution that would be needed)
 * @param leanShare       the "lean" variant spends this share of the expenses, default 0.7
 * @param fatShare        the "comfortable" variant spends this share, default 1.3
 */
public record FiRequest(
        StartMode startMode,
        BigDecimal capital,
        BigDecimal monthlyExpenses,
        BigDecimal withdrawalRate,
        BigDecimal taxRate,
        BigDecimal gainShare,
        BigDecimal monthlyContribution,
        BigDecimal contributionGrowth,
        BigDecimal annualReturn,
        BigDecimal annualInflation,
        BigDecimal annualFee,
        Integer horizonYears,
        Integer currentAge,
        Integer targetYears,
        BigDecimal leanShare,
        BigDecimal fatShare) {}
