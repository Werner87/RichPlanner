package pl.richplanner.domain.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class FiPlannerTest {

    private static final FiPlanner PLANNER = new FiPlanner();

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static FiPlanner.Assumptions assumptions(String capital, String monthly, String annualReturn, String inflation) {
        return new FiPlanner.Assumptions(d(capital), d(monthly), BigDecimal.ZERO, d(annualReturn), d(inflation),
                BigDecimal.ZERO, LocalDate.parse("2026-01-01"));
    }

    @Test
    void fiNumberWithoutTaxIsAnnualExpensesOverWithdrawalRate() {
        assertDecimal("1500000.00", FiPlanner.fiNumber(d("5000"), d("0.04"), BigDecimal.ZERO, d("0.5")));
    }

    @Test
    void taxOnTheGainShareRaisesTheCapitalNeeded() {
        // 19% on half of each withdrawal: gross = net / (1 - 0.095)
        assertDecimal("1657458.56", FiPlanner.fiNumber(d("5000"), d("0.04"), d("0.19"), d("0.5")));
        assertDecimal("66298.34", FiPlanner.annualGrossWithdrawal(d("5000"), d("0.19"), d("0.5")));
    }

    @Test
    void grossWithdrawalMinusTaxIsWhatIsSpent() {
        BigDecimal gross = FiPlanner.annualGrossWithdrawal(d("5000"), d("0.19"), d("0.5"));
        BigDecimal tax = FiPlanner.annualTax(d("5000"), d("0.19"), d("0.5"));

        assertDecimal("60000", gross.subtract(tax).setScale(0, java.math.RoundingMode.HALF_UP));
    }

    @Test
    void invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> FiPlanner.fiNumber(BigDecimal.ZERO, d("0.04"), BigDecimal.ZERO, d("0.5")));
        assertThrows(IllegalArgumentException.class, () -> FiPlanner.fiNumber(d("1000"), BigDecimal.ZERO, BigDecimal.ZERO, d("0.5")));
        assertThrows(IllegalArgumentException.class, () -> FiPlanner.fiNumber(d("1000"), d("0.04"), BigDecimal.ONE, BigDecimal.ONE));
    }

    @Test
    void withoutReturnTheTargetIsReachedByContributionsAlone() {
        var a = assumptions("0", "1000", "0", "0");
        var path = PLANNER.path(a, 120);

        var reached = FiPlanner.reached(path, d("12000"));

        assertTrue(reached.isPresent());
        assertEquals(12, reached.get().month());
    }

    @Test
    void unreachableTargetGivesNothing() {
        var path = PLANNER.path(assumptions("0", "100", "0", "0"), 12);

        assertFalse(FiPlanner.reached(path, d("1000000")).isPresent());
    }

    @Test
    void coastCapitalGrowsToTheTargetWithoutContributions() {
        var a = assumptions("0", "0", "0.07", "0.03");
        BigDecimal target = d("1000000");

        BigDecimal coast = PLANNER.coastNumber(a, target, 240);
        var path = PLANNER.path(new FiPlanner.Assumptions(coast, BigDecimal.ZERO, BigDecimal.ZERO, d("0.07"), d("0.03"),
                BigDecimal.ZERO, a.startDate()), 240);

        // Rounding the coast figure to grosz leaves the result within a few zloty of the target.
        BigDecimal difference = path.finalPoint().realValue().subtract(target).abs();
        assertTrue(difference.compareTo(d("1")) < 0, "difference " + difference);
    }

    @Test
    void coastCapitalIsSmallerWhenReturnsAreHigher() {
        BigDecimal low = PLANNER.coastNumber(assumptions("0", "0", "0.04", "0.03"), d("1000000"), 240);
        BigDecimal high = PLANNER.coastNumber(assumptions("0", "0", "0.08", "0.03"), d("1000000"), 240);

        assertTrue(high.compareTo(low) < 0);
    }

    @Test
    void requiredContributionReachesTheTargetAndOneLessDoesNot() {
        var a = assumptions("10000", "0", "0.06", "0.03");
        BigDecimal target = d("500000");

        BigDecimal required = PLANNER.requiredContribution(a, target, 180).orElseThrow();

        var enough = PLANNER.path(a.withMonthlyContribution(required), 180).finalPoint().realValue();
        var short_ = PLANNER.path(a.withMonthlyContribution(required.subtract(BigDecimal.ONE)), 180).finalPoint().realValue();
        assertTrue(enough.compareTo(target) >= 0);
        assertTrue(short_.compareTo(target) < 0);
    }

    @Test
    void noContributionIsNeededWhenCapitalAlreadyGrowsToTheTarget() {
        var a = assumptions("400000", "0", "0.07", "0.02");

        assertDecimal("0", PLANNER.requiredContribution(a, d("500000"), 120).orElseThrow());
    }
}
