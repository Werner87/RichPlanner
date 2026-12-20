package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.domain.simulation.MonthlyPoint;
import pl.richplanner.domain.simulation.ValueBasis;
import pl.richplanner.domain.tax.IncomeProjection;
import pl.richplanner.domain.tax.WithdrawalResult;

/**
 * A forecast. Everything in it is simulated from assumptions, never real data; the real portfolio is
 * only read to set the starting point and is not changed.
 */
public record SimulationResponse(
        Start start, List<Scenario> scenarios, List<SensitivityItem> sensitivity, List<String> notes) {

    /** {@code initialCapital} and {@code initialCostBasis} are totals over {@code parts}. */
    public record Start(
            StartMode mode,
            LocalDate startDate,
            BigDecimal initialCapital,
            BigDecimal initialCostBasis,
            List<StartPart> parts) {}

    /** One account (or the typed-in capital) with the assumptions that were used for it. */
    public record StartPart(
            Long accountId,
            String name,
            BigDecimal initialCapital,
            BigDecimal initialCostBasis,
            BigDecimal monthlyContribution,
            BigDecimal taxRate) {}

    /**
     * @param name         CONSERVATIVE, BASE or OPTIMISTIC
     * @param annualReturn the return used, or null when accounts use different returns
     * @param points       the sum of all parts, month 0 to the horizon
     * @param goal         null when no goal was requested
     * @param income       null when no withdrawal rate was requested; computed at the end of the horizon
     * @param withdrawal   null when no one-off withdrawal was requested
     * @param parts        the same figures for each account separately
     */
    public record Scenario(
            String name,
            BigDecimal annualReturn,
            List<MonthlyPoint> points,
            Goal goal,
            IncomeProjection income,
            WithdrawalResult withdrawal,
            List<PartResult> parts) {}

    public record PartResult(
            Long accountId,
            String name,
            BigDecimal annualReturn,
            List<MonthlyPoint> points,
            IncomeProjection income,
            WithdrawalResult withdrawal) {}

    /** {@code month} and {@code date} are null when the target is not reached within the horizon. */
    public record Goal(BigDecimal amount, ValueBasis basis, Integer month, LocalDate date) {}

    /** Effect of changing one assumption on the final nominal value of the base scenario. */
    public record SensitivityItem(String label, BigDecimal baseFinal, BigDecimal variantFinal, BigDecimal difference) {}
}