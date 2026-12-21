package pl.richplanner.app;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import pl.richplanner.domain.budget.BudgetCalculator;
import pl.richplanner.domain.budget.BudgetCalculator.Frequency;
import pl.richplanner.domain.budget.BudgetCalculator.Line;
import pl.richplanner.domain.budget.BudgetCalculator.Summary;

/**
 * Validates a budget typed by the user and summarizes it. It reads and writes nothing: the lines are kept by the
 * app as a setting, and this only turns them into figures. Invalid input raises {@link IllegalArgumentException}
 * with a message fit to show to the user.
 */
public final class BudgetService {

    static final int MAX_LINES = 100;
    private static final int MAX_NAME = 60;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000");

    /** One income or expense as typed. {@code category} is only used for expenses. */
    public record LineRequest(String name, String category, BigDecimal amount, Frequency frequency) {}

    public record BudgetRequest(List<LineRequest> incomes, List<LineRequest> expenses) {}

    public Summary summarize(BudgetRequest request) {
        List<LineRequest> incomes = request.incomes() == null ? List.of() : request.incomes();
        List<LineRequest> expenses = request.expenses() == null ? List.of() : request.expenses();
        if (incomes.size() + expenses.size() > MAX_LINES) {
            throw new IllegalArgumentException("Budżet może mieć najwyżej " + MAX_LINES + " pozycji.");
        }
        return BudgetCalculator.summarize(lines(incomes, "Przychód"), lines(expenses, "Wydatek"));
    }

    private static List<Line> lines(List<LineRequest> requests, String label) {
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            LineRequest r = requests.get(i);
            String where = label + " " + (i + 1);
            if (r == null || r.name() == null || r.name().isBlank()) {
                throw new IllegalArgumentException(where + ": wpisz nazwę.");
            }
            if (r.name().strip().length() > MAX_NAME) {
                throw new IllegalArgumentException(where + ": nazwa może mieć najwyżej " + MAX_NAME + " znaków.");
            }
            if (r.amount() == null || r.amount().signum() < 0 || r.amount().compareTo(MAX_AMOUNT) > 0) {
                throw new IllegalArgumentException(where + " („" + r.name().strip() + "”): podaj kwotę od zera w górę.");
            }
            if (r.frequency() == null) {
                throw new IllegalArgumentException(where + ": wybierz, czy kwota jest miesięczna, czy roczna.");
            }
            lines.add(new Line(r.name().strip(), r.category(), r.amount(), r.frequency()));
        }
        return lines;
    }
}