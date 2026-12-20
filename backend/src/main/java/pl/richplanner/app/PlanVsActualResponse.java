package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The plan laid over the real valuations. Real points are only dates of imports; nothing is interpolated or
 * invented between them. Values are gross (before tax) and nominal, like the reports.
 */
public record PlanVsActualResponse(
        Baseline baseline,
        List<Comparison> points,
        Comparison latest,
        List<LocalDate> availableBaselines,
        List<String> notes) {

    /** @param value what the portfolio was worth on that day; the plan starts from it */
    public record Baseline(LocalDate date, BigDecimal value) {}

    /**
     * One real valuation compared with the plan on the same day.
     *
     * @param actual         real value
     * @param planned        what the plan predicted for that day
     * @param difference     actual minus planned
     * @param differenceRatio difference as a fraction of the planned value
     * @param monthsAhead    positive when the real value is the one the plan reaches that many months later,
     *                       negative when the plan had it that many months earlier; null if the plan never
     *                       reaches it within its horizon
     * @param actualContributions net money paid in since the baseline (real, from cash operations)
     * @param plannedContributions what the plan assumed would be paid in since the baseline
     * @param marketEffect   the part of the difference not explained by different contributions
     */
    public record Comparison(
            LocalDate date,
            int monthsSinceBaseline,
            BigDecimal actual,
            BigDecimal planned,
            BigDecimal difference,
            BigDecimal differenceRatio,
            Integer monthsAhead,
            BigDecimal actualContributions,
            BigDecimal plannedContributions,
            BigDecimal marketEffect) {}
}