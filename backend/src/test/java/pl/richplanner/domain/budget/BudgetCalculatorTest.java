package pl.richplanner.domain.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.budget.BudgetCalculator.Frequency;
import pl.richplanner.domain.budget.BudgetCalculator.Line;

class BudgetCalculatorTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static Line monthly(String name, String category, String amount) {
        return new Line(name, category, d(amount), Frequency.MONTHLY);
    }

    @Test
    void surplusAndSavingsRateComeFromIncomeMinusExpenses() {
        var summary = BudgetCalculator.summarize(
                List.of(monthly("Pensja", null, "8000")),
                List.of(monthly("Czynsz", "Mieszkanie", "2500"), monthly("Jedzenie", "Jedzenie", "1500")));

        assertDecimal("8000", summary.monthlyIncome());
        assertDecimal("4000", summary.monthlyExpenses());
        assertDecimal("4000", summary.monthlySurplus());
        assertDecimal("0.5", summary.savingsRate());
        assertDecimal("96000", summary.annualIncome());
        assertDecimal("48000", summary.annualExpenses());
        assertDecimal("48000", summary.annualSurplus());
    }

    @Test
    void aYearlyAmountCountsAsOneTwelfthPerMonth() {
        var summary = BudgetCalculator.summarize(
                List.of(monthly("Pensja", null, "5000")),
                List.of(new Line("Ubezpieczenie", "Rachunki", d("1200"), Frequency.YEARLY)));

        assertDecimal("100", summary.monthlyExpenses());
        assertDecimal("1200", summary.annualExpenses());
    }

    @Test
    void spendingMoreThanEarningGivesANegativeRate() {
        var summary = BudgetCalculator.summarize(
                List.of(monthly("Pensja", null, "3000")), List.of(monthly("Wszystko", null, "4500")));

        assertDecimal("-1500", summary.monthlySurplus());
        assertDecimal("-0.5", summary.savingsRate());
    }

    @Test
    void withoutIncomeThereIsNoSavingsRate() {
        var summary = BudgetCalculator.summarize(List.of(), List.of(monthly("Czynsz", "Mieszkanie", "1000")));

        assertNull(summary.savingsRate());
        assertDecimal("-1000", summary.monthlySurplus());
    }

    @Test
    void emptyBudgetIsAllZero() {
        var summary = BudgetCalculator.summarize(List.of(), List.of());

        assertDecimal("0", summary.monthlySurplus());
        assertNull(summary.savingsRate());
        assertTrue(summary.categories().isEmpty());
    }

    @Test
    void categoriesAreGroupedSortedAndSumToOne() {
        var summary = BudgetCalculator.summarize(
                List.of(monthly("Pensja", null, "9000")),
                List.of(
                        monthly("Czynsz", "Mieszkanie", "2000"),
                        monthly("Prąd", "Mieszkanie", "400"),
                        monthly("Kino", "Rozrywka", "200"),
                        monthly("Różne", "  ", "400")));

        assertEquals(3, summary.categories().size());
        assertEquals("Mieszkanie", summary.categories().get(0).name());
        assertDecimal("2400", summary.categories().get(0).monthly());
        assertDecimal("0.8", summary.categories().get(0).share());
        assertEquals("Inne", summary.categories().get(1).name());
        assertEquals("Rozrywka", summary.categories().get(2).name());
        BigDecimal total = summary.categories().stream().map(BudgetCalculator.Category::share)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertDecimal("1", total);
    }

    @Test
    void sumsAreRoundedOnlyAtTheEnd() {
        // Three yearly amounts of 100 are 25 per month together, not 3 * 8.33.
        var summary = BudgetCalculator.summarize(
                List.of(),
                List.of(
                        new Line("A", null, d("100"), Frequency.YEARLY),
                        new Line("B", null, d("100"), Frequency.YEARLY),
                        new Line("C", null, d("100"), Frequency.YEARLY)));

        assertDecimal("25", summary.monthlyExpenses());
        assertDecimal("300", summary.annualExpenses());
    }
}
