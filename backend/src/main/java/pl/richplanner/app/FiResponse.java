package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import pl.richplanner.domain.scenario.StartMode;

/**
 * Result of the financial-independence calculation. Every amount is in today's money (real, gross) unless a
 * field says otherwise. This is a forecast from the user's assumptions, never real data.
 */
public record FiResponse(
        Start start,
        List<Variant> variants,
        Target target,
        List<Lever> levers,
        List<PathPoint> path,
        List<String> notes) {

    public record Start(StartMode mode, LocalDate startDate, BigDecimal capital) {}

    /**
     * One spending level (lean, standard or comfortable).
     *
     * @param annualGross  yearly withdrawal before tax
     * @param annualTax    tax part of it
     * @param annualNet    what is left to spend ({@code monthlyExpenses * 12})
     * @param progress     capital / fiNumber as a fraction; may exceed 1
     * @param missing      what is still missing, never negative
     * @param months       months until the capital reaches {@code fiNumber}; 0 when already there; null when it
     *                     is not reached within the horizon
     * @param years        {@code months} in years with one decimal
     * @param ageAtFi      current age plus the time needed; null when no age was given or it is not reached
     * @param coastNumber  capital that would grow to {@code fiNumber} untouched by the target date; null when no
     *                     target was given
     */
    public record Variant(
            String name,
            BigDecimal monthlyExpenses,
            BigDecimal fiNumber,
            BigDecimal annualGross,
            BigDecimal annualTax,
            BigDecimal annualNet,
            BigDecimal progress,
            BigDecimal missing,
            boolean reached,
            Integer months,
            LocalDate date,
            BigDecimal years,
            Integer ageAtFi,
            BigDecimal coastNumber,
            Boolean coastReached) {}

    /** What it takes to be independent (standard level) in {@code years} years. */
    public record Target(
            int years, boolean achievable, BigDecimal requiredMonthly, BigDecimal currentMonthly, BigDecimal extraMonthly) {}

    /** The effect of changing one assumption of the standard level. */
    public record Lever(String label, Integer months, Integer deltaMonths) {}

    public record PathPoint(int month, LocalDate date, BigDecimal realValue, BigDecimal nominalValue) {}
}
