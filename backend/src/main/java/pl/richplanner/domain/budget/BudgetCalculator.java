package pl.richplanner.domain.budget;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pl.richplanner.domain.Rounding;

/**
 * Household budget arithmetic: what comes in, what goes out, what is left, and the savings rate.
 * Every figure is turned into a monthly equivalent first (a yearly amount is one twelfth). Amounts are summed at the
 * internal scale and rounded to money only when reported.
 */
public final class BudgetCalculator {

    public static final String UNCATEGORIZED = "Inne";
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    private BudgetCalculator() {}

    public enum Frequency {
        MONTHLY,
        YEARLY
    }

    /** One income or expense. A blank category counts as {@link #UNCATEGORIZED}. */
    public record Line(String name, String category, BigDecimal amount, Frequency frequency) {
        BigDecimal monthly() {
            return frequency == Frequency.YEARLY
                    ? amount.divide(TWELVE, Rounding.INTERNAL_SCALE, Rounding.MODE)
                    : amount;
        }

        String categoryOrDefault() {
            return category == null || category.isBlank() ? UNCATEGORIZED : category.strip();
        }
    }

    /** @param share part of all expenses, as a fraction (0.25 = 25%) */
    public record Category(String name, BigDecimal monthly, BigDecimal share) {}

    /**
     * @param savingsRate surplus as a fraction of income; negative when spending more than earning; null without income
     * @param categories  expenses by category, largest first
     */
    public record Summary(
            BigDecimal monthlyIncome,
            BigDecimal monthlyExpenses,
            BigDecimal monthlySurplus,
            BigDecimal savingsRate,
            BigDecimal annualIncome,
            BigDecimal annualExpenses,
            BigDecimal annualSurplus,
            List<Category> categories) {}

    public static Summary summarize(List<Line> incomes, List<Line> expenses) {
        BigDecimal income = sum(incomes);
        BigDecimal spending = sum(expenses);
        BigDecimal surplus = income.subtract(spending);
        BigDecimal rate = income.signum() == 0 ? null : surplus.divide(income, 6, Rounding.MODE);

        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        for (Line line : expenses) {
            byCategory.merge(line.categoryOrDefault(), line.monthly(), BigDecimal::add);
        }
        List<Category> categories = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : byCategory.entrySet()) {
            BigDecimal share = spending.signum() == 0
                    ? BigDecimal.ZERO.setScale(6)
                    : entry.getValue().divide(spending, 6, Rounding.MODE);
            categories.add(new Category(entry.getKey(), Rounding.money(entry.getValue()), share));
        }
        categories.sort(Comparator.comparing(Category::monthly).reversed().thenComparing(Category::name));

        return new Summary(
                Rounding.money(income),
                Rounding.money(spending),
                Rounding.money(surplus),
                rate,
                Rounding.money(income.multiply(TWELVE)),
                Rounding.money(spending.multiply(TWELVE)),
                Rounding.money(surplus.multiply(TWELVE)),
                categories);
    }

    private static BigDecimal sum(List<Line> lines) {
        return lines.stream().map(Line::monthly).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}