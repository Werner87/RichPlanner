package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.richplanner.app.BudgetService.BudgetRequest;
import pl.richplanner.app.BudgetService.LineRequest;
import pl.richplanner.domain.budget.BudgetCalculator.Frequency;

class BudgetServiceTest {

    private final BudgetService service = new BudgetService();

    private static LineRequest line(String name, String amount) {
        return new LineRequest(name, null, new BigDecimal(amount), Frequency.MONTHLY);
    }

    @Test
    void summarizesValidLines() {
        var summary = service.summarize(new BudgetRequest(List.of(line("Pensja", "6000")), List.of(line("Czynsz", "2000"))));

        assertTrue(new BigDecimal("4000").compareTo(summary.monthlySurplus()) == 0);
        assertTrue(new BigDecimal("0.666667").compareTo(summary.savingsRate()) == 0);
    }

    @Test
    void nullListsMeanAnEmptyBudget() {
        var summary = service.summarize(new BudgetRequest(null, null));

        assertTrue(summary.categories().isEmpty());
    }

    @Test
    void invalidLinesAreRejectedWithAMessageSayingWhere() {
        var blankName = new BudgetRequest(List.of(line(" ", "10")), List.of());
        var negative = new BudgetRequest(List.of(), List.of(line("Czynsz", "-1")));
        var noAmount = new BudgetRequest(List.of(), List.of(new LineRequest("X", null, null, Frequency.MONTHLY)));
        var noFrequency = new BudgetRequest(List.of(), List.of(new LineRequest("X", null, BigDecimal.ONE, null)));
        var longName = new BudgetRequest(List.of(line("x".repeat(61), "1")), List.of());

        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.summarize(blankName)).getMessage().contains("Przychód 1"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.summarize(negative)).getMessage().contains("Wydatek 1"));
        assertThrows(IllegalArgumentException.class, () -> service.summarize(noAmount));
        assertThrows(IllegalArgumentException.class, () -> service.summarize(noFrequency));
        assertThrows(IllegalArgumentException.class, () -> service.summarize(longName));
    }

    @Test
    void tooManyLinesAreRejected() {
        List<LineRequest> many = new ArrayList<>();
        for (int i = 0; i <= BudgetService.MAX_LINES; i++) {
            many.add(line("L" + i, "1"));
        }

        assertThrows(IllegalArgumentException.class, () -> service.summarize(new BudgetRequest(many, List.of())));
    }
}