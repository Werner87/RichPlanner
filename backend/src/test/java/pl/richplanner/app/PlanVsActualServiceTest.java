package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlanVsActualServiceTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static PortfolioHistory.Point value(String date, String netWorth) {
        return new PortfolioHistory.Point(Instant.parse(date + "T12:00:00Z"), d(netWorth), BigDecimal.ZERO, d(netWorth));
    }

    private static CapitalHistory.Point paid(String date, String capital) {
        return new CapitalHistory.Point(LocalDate.parse(date), d(capital), BigDecimal.ZERO, BigDecimal.ZERO);
    }

    private static PlanVsActualRequest request(String monthly, String annualReturn) {
        return new PlanVsActualRequest(null, null, d(monthly), null, d(annualReturn), null);
    }

    private static PlanVsActualService service(PortfolioHistory history, CapitalHistory capital) {
        return new PlanVsActualService(() -> history, () -> capital);
    }

    private static PlanVsActualService oneAccount(List<PortfolioHistory.Point> points, List<CapitalHistory.Point> capital) {
        return service(new PortfolioHistory(List.of(new PortfolioHistory.AccountSeries(1, "A", points))),
                new CapitalHistory(List.of(new CapitalHistory.AccountCapital(1, "A", capital))));
    }

    @Test
    void aPlanWithoutReturnOrContributionsStaysAtTheStartingValue() {
        var service = oneAccount(List.of(value("2026-01-01", "10000"), value("2026-07-01", "10500")),
                List.of(paid("2025-12-01", "10000")));

        var response = service.run(request("0", "0"));

        assertEquals(LocalDate.parse("2026-01-01"), response.baseline().date());
        assertDecimal("10000", response.baseline().value());
        var point = response.latest();
        assertDecimal("10000.00", point.planned());
        assertDecimal("500.00", point.difference());
        assertDecimal("0.05", point.differenceRatio());
        assertEquals(6, point.monthsSinceBaseline());
    }

    @Test
    void realValueAbovePlanMeansAheadAndItsMonthsAreWhenThePlanGetsThere() {
        // The plan adds 1000 a month with no return: 10000 + 1000 * month.
        var service = oneAccount(List.of(value("2026-01-01", "10000"), value("2026-07-01", "18000")),
                List.of(paid("2025-12-01", "10000")));

        var point = service.run(request("1000", "0")).latest();

        assertEquals(6, point.monthsSinceBaseline());
        assertDecimal("16000.00", point.planned());
        assertDecimal("2000.00", point.difference());
        assertEquals(2, point.monthsAhead());
    }

    @Test
    void realValueBelowPlanIsNegativeMonths() {
        var service = oneAccount(List.of(value("2026-01-01", "10000"), value("2026-07-01", "14000")),
                List.of(paid("2025-12-01", "10000")));

        var point = service.run(request("1000", "0")).latest();

        assertDecimal("-2000.00", point.difference());
        assertEquals(-2, point.monthsAhead());
    }

    @Test
    void contributionsAndMarketEffectAreSeparated() {
        // Real: 5000 paid in since the baseline. The plan assumed 6 * 500 = 3000.
        var service = oneAccount(List.of(value("2026-01-01", "10000"), value("2026-07-01", "16000")),
                List.of(paid("2025-12-01", "10000"), paid("2026-03-01", "15000")));

        var point = service.run(request("500", "0")).latest();

        assertDecimal("5000.00", point.actualContributions());
        assertDecimal("3000.00", point.plannedContributions());
        assertDecimal("13000.00", point.planned());
        assertDecimal("3000.00", point.difference());
        // 3000 difference, 2000 of it explained by paying in more, 1000 by the market.
        assertDecimal("1000.00", point.marketEffect());
    }

    @Test
    void anotherBaselineStartsTheComparisonLater() {
        var service = oneAccount(
                List.of(value("2026-01-01", "10000"), value("2026-04-01", "11000"), value("2026-10-01", "12000")),
                List.of(paid("2025-12-01", "10000")));

        var response = service.run(new PlanVsActualRequest(null, LocalDate.parse("2026-04-01"), d("0"), null, d("0"), null));

        assertEquals(LocalDate.parse("2026-04-01"), response.baseline().date());
        assertEquals(1, response.points().size());
        assertDecimal("11000", response.points().get(0).planned());
        assertEquals(List.of(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-04-01")), response.availableBaselines());
    }

    @Test
    void allAccountsAreSummedOnlyOnDaysEveryAccountHasAReport() {
        var first = new PortfolioHistory.AccountSeries(1, "A",
                List.of(value("2026-01-01", "10000"), value("2026-03-01", "11000"), value("2026-07-01", "12000")));
        var second = new PortfolioHistory.AccountSeries(2, "B",
                List.of(value("2026-01-01", "5000"), value("2026-07-01", "6000")));
        var service = service(new PortfolioHistory(List.of(first, second)), new CapitalHistory(List.of()));

        var response = service.run(request("0", "0"));

        assertDecimal("15000", response.baseline().value());
        assertEquals(1, response.points().size());
        assertDecimal("18000.00", response.latest().actual());
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("Pominięto")));
    }

    @Test
    void oneAccountCanBeChosen() {
        var first = new PortfolioHistory.AccountSeries(1, "A", List.of(value("2026-01-01", "10000"), value("2026-07-01", "12000")));
        var second = new PortfolioHistory.AccountSeries(2, "B", List.of(value("2026-01-01", "5000")));
        var service = service(new PortfolioHistory(List.of(first, second)), new CapitalHistory(List.of()));

        var response = service.run(new PlanVsActualRequest(1L, null, d("0"), null, d("0"), null));

        assertDecimal("10000", response.baseline().value());
        assertDecimal("12000.00", response.latest().actual());
    }

    @Test
    void tooFewReportsAndInvalidInputAreRejected() {
        var single = oneAccount(List.of(value("2026-01-01", "10000")), List.of());
        assertThrows(IllegalArgumentException.class, () -> single.run(request("0", "0")));

        var two = oneAccount(List.of(value("2026-01-01", "10000"), value("2026-07-01", "11000")), List.of());
        assertThrows(IllegalArgumentException.class, () -> two.run(request("-1", "0")));
        assertThrows(IllegalArgumentException.class,
                () -> two.run(new PlanVsActualRequest(null, null, d("0"), null, null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> two.run(new PlanVsActualRequest(null, LocalDate.parse("2026-02-01"), d("0"), null, d("0"), null)));
        assertThrows(IllegalArgumentException.class,
                () -> two.run(new PlanVsActualRequest(null, LocalDate.parse("2026-07-01"), d("0"), null, d("0"), null)));
        assertThrows(IllegalArgumentException.class,
                () -> two.run(new PlanVsActualRequest(99L, null, d("0"), null, d("0"), null)));
        assertNotNull(two.run(request("0", "0")));
    }

    @Test
    void aStartingValueOfZeroIsRejected() {
        var service = oneAccount(List.of(value("2026-01-01", "0"), value("2026-07-01", "100")), List.of());

        assertThrows(IllegalArgumentException.class, () -> service.run(request("0", "0")));
    }
}