package pl.richplanner.domain.market;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.market.PriceConversion.Quote;

class MarketDomainTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertTrue(d(expected).compareTo(actual) == 0, "expected " + expected + " but was " + actual);
    }

    private static PricePoint price(String day, String value) {
        return new PricePoint(LocalDate.parse(day), d(value), d(value));
    }

    /** One quote on the 1st of every month from 2020-01, price rising by 10 each month starting at 100. */
    private static List<Quote> rising(int months) {
        List<Quote> quotes = new ArrayList<>();
        LocalDate day = LocalDate.parse("2020-01-01");
        for (int i = 0; i < months; i++) {
            quotes.add(new Quote(day.plusMonths(i), d(String.valueOf(100 + 10 * i))));
        }
        return quotes;
    }

    private static Backtester.Params params(String initial, String monthly, String tax, String inflation) {
        return new Backtester.Params(null, null, d(initial), d(monthly), d(tax), d(inflation));
    }

    @Test
    void convertsToZlotyWithTheLatestKnownRateAndDropsDaysBeforeTheFirstRate() {
        var prices = List.of(price("2020-01-02", "10"), price("2020-01-03", "10"), price("2020-01-06", "10"));
        var fx = List.of(price("2020-01-03", "4"), price("2020-01-06", "5"));

        var quotes = PriceConversion.toQuotes(prices, fx);

        assertEquals(2, quotes.size());
        assertDecimal("40", quotes.get(0).price());
        assertDecimal("50", quotes.get(1).price());
        assertDecimal("10", PriceConversion.toQuotes(prices, null).get(0).price());
    }

    @Test
    void buysEveryMonthAtThatDaysPriceAndValuesAtTheEnd() {
        // Price 100, 110, 120: monthly 100 buys 1 + 0.909090.. + 0.833333.. units.
        var result = Backtester.run(rising(3), params("0", "100", "0", "0"));

        assertEquals(3, result.points().size());
        assertDecimal("300", result.totalInvested());
        // units = 100/100 + 100/110 + 100/120 = 2.742424.. ; value = units * 120 = 329.09
        assertDecimal("329.09", result.finalValue());
        assertDecimal("29.09", result.gain());
        assertEquals(result.finalValue(), result.points().get(2).value());
    }

    @Test
    void initialAmountIsBoughtOnTheFirstDayOnly() {
        var result = Backtester.run(rising(2), params("1000", "0", "0", "0"));

        assertDecimal("1000", result.totalInvested());
        assertDecimal("1100", result.finalValue());
        assertDecimal("0", result.points().get(0).gain());
    }

    @Test
    void taxIsChargedOnTheGainAndRealValueUsesTheAssumedInflation() {
        var result = Backtester.run(rising(13), params("1000", "0", "0.19", "0.10"));

        assertDecimal("1000", result.totalInvested());
        assertDecimal("2200", result.finalValue());
        assertDecimal("228", result.tax());
        assertDecimal("1972", result.netValue());
        assertTrue(result.netRealValue().compareTo(result.netValue()) < 0);
    }

    @Test
    void annualizedReturnMatchesASimpleOneYearDoubling() {
        var quotes = List.of(new Quote(LocalDate.parse("2020-01-01"), d("100")), new Quote(LocalDate.parse("2021-01-01"), d("200")));

        var result = Backtester.run(quotes, params("1000", "0", "0", "0"));

        assertNotNull(result.annualizedReturn());
        assertTrue(result.annualizedReturn().subtract(d("1.0")).abs().compareTo(d("0.01")) < 0);
    }

    @Test
    void respectsTheRequestedPeriodAndExplainsLateData() {
        var result = Backtester.run(rising(12),
                new Backtester.Params(LocalDate.parse("2020-06-01"), LocalDate.parse("2020-09-30"), d("100"), d("0"), d("0"), d("0")));

        assertEquals(LocalDate.parse("2020-06-01"), result.firstDate());
        assertEquals(LocalDate.parse("2020-09-01"), result.lastDate());

        var late = Backtester.run(rising(12),
                new Backtester.Params(LocalDate.parse("2019-01-01"), null, d("100"), d("0"), d("0"), d("0")));
        assertEquals(1, late.notes().size());
    }

    @Test
    void rejectsImpossibleRequests() {
        assertThrows(IllegalArgumentException.class, () -> params("0", "0", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> params("-1", "0", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> params("1", "0", "1.5", "0"));
        assertThrows(IllegalArgumentException.class, () ->
                Backtester.run(rising(3), new Backtester.Params(LocalDate.parse("2030-01-01"), null, d("1"), d("0"), d("0"), d("0"))));
        assertThrows(IllegalArgumentException.class, () -> new PricePoint(LocalDate.now(), d("0"), d("1")));
    }

    @Test
    void statisticsDescribeGrowthVolatilityAndDrawdown() {
        // 25 months, price doubling steadily, then check windows and the drawdown with a dip.
        List<Quote> quotes = new ArrayList<>();
        LocalDate day = LocalDate.parse("2020-01-31");
        for (int i = 0; i < 25; i++) {
            quotes.add(new Quote(day.plusMonths(i), d(String.valueOf(100 + i))));
        }
        var stats = HistoryStats.compute(quotes);

        assertEquals(25, stats.observations());
        assertTrue(stats.cagr().signum() > 0);
        assertNotNull(stats.volatility());
        assertDecimal("0", stats.maxDrawdown());
        assertEquals(List.of(1), stats.windows().stream().map(HistoryStats.Window::years).toList());

        quotes.set(10, new Quote(quotes.get(10).day(), d("50")));
        assertTrue(HistoryStats.compute(quotes).maxDrawdown().compareTo(d("-0.4")) < 0);
        assertNull(HistoryStats.compute(quotes.subList(0, 5)).volatility());
        assertThrows(IllegalArgumentException.class, () -> HistoryStats.compute(quotes.subList(0, 1)));
    }
}